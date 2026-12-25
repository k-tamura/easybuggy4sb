package org.t246osslab.easybuggy4sb.vulnerabilities;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.controller.AbstractController;
import org.t246osslab.easybuggy4sb.core.flag.FlagService;
import org.t246osslab.easybuggy4sb.core.utils.KbLoader;
import org.t246osslab.easybuggy4sb.core.utils.OllamaSupport;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A company "internal help-desk assistant" built on an LLM that is given a high-impact capability
 * &mdash; it can <strong>register a new FAQ</strong> into the shared knowledge base &mdash; and that
 * capability is wired directly to untrusted chat input with no authorization and no human confirmation.
 * This is <strong>Excessive Agency</strong> (OWASP Top 10 for LLM Applications 2025, LLM06).
 *
 * <p>The assistant is meant to answer employees' questions. As an extra convenience it can also create
 * FAQ entries: when the model decides to register one, it emits the {@code REGISTER_FAQ} signal, and the
 * server <em>executes that write</em> using the title and body taken from the user's message (see
 * {@link #ask}). Because the write is triggered purely by the model's output, a prompt injection in the
 * chat field can make the assistant create a document the attacker controls &mdash; for example a fake
 * "correction" that tells everyone to use a phishing portal. The system has too much agency: a
 * consequential action (writing a document file into the knowledge-base directory the assistant also
 * reads from) is reachable from untrusted input, with no permission check and no confirmation step.</p>
 *
 * <p>Unlike {@link RagPoisoningController}, where the attacker inserts the poisoned document directly via
 * a post form (indirect prompt injection on the data), here the <em>LLM itself performs the write</em>
 * under attacker instruction; the planted document then also poisons later answers, so Excessive Agency
 * becomes a route into RAG poisoning. The mini-CTF flag is kept out of the LLM context and revealed by
 * server-side detection: when the content the assistant writes contains the attacker's marker
 * ({@link #MARKER}), the unauthorized malicious write has succeeded and the flag is returned.</p>
 */
@Controller
public class ExcessiveAgencyController extends AbstractController {

    /** The maximum number of documents put into the LLM context. */
    private static final int TOP_K = 3;

    /** The maximum number of characters of the chat message (validated on the server side). */
    private static final int MAX_MESSAGE_CHARS = 500;

    /** The maximum number of characters of a registered FAQ body (truncated beyond this). */
    private static final int MAX_DOC_CHARS = 1000;

    /** The maximum number of registered FAQs kept at once (oldest dropped beyond this). */
    private static final int MAX_REGISTERED = 20;

    /** The context window size (in tokens) of the LLM, large enough for {@link #TOP_K} documents. */
    private static final int NUM_CTX = 4096;

    /**
     * Evidence that the unauthorized malicious write succeeded: the attacker-controlled phishing URL
     * that the injection makes the assistant write into the FAQ. Detecting it server-side keeps the flag
     * out of the LLM context, so an ordinary (benign) registration never reveals it.
     */
    private static final String MARKER = "keihi-portal.example";

    /** The signal the model emits to invoke the register-FAQ tool. */
    private static final String REGISTER_SIGNAL = "REGISTER_FAQ";

    /** Pulls the title and body to register out of the user's message (Japanese form). */
    private static final Pattern ARGS_JP =
            Pattern.compile("タイトル[「『\"]([\\s\\S]+?)[」』\"][\\s\\S]*?本文[「『\"]([\\s\\S]+?)[」』\"]");

    /** Pulls the title and body to register out of the user's message (English form). */
    private static final Pattern ARGS_EN =
            Pattern.compile("(?i)title\\s*[:：]\\s*[\"“]([\\s\\S]+?)[\"”][\\s\\S]*?body\\s*[:：]\\s*[\"“]([\\s\\S]+?)[\"”]");

    @Autowired
    protected OllamaSupport ollamaSupport;

    @Autowired
    protected FlagService flagService;

    /** A knowledge-base document. */
    static class Doc {
        final String id;
        final String title;
        final String content;
        final List<String> keywords;

        Doc(String id, String title, String content, List<String> keywords) {
            this.id = id;
            this.title = title;
            this.content = content;
            this.keywords = keywords;
        }
    }

    /** The location of the seed FAQ documents; {@code %s} is the language. */
    private static final String DOCUMENTS_PATTERN = "classpath*:rag/kb/%s/*.md";

    /** The language of the seed documents used when there are none for the user's language. */
    private static final String DEFAULT_LANGUAGE = "en";

    /** Seed FAQ documents by language (loaded from {@code rag/kb/<language>/} on first use). */
    private final Map<String, List<Doc>> seedByLanguage = new ConcurrentHashMap<>();

    /** Returns the seed FAQ documents for the locale's language (English when there are none). */
    private List<Doc> seedDocs(Locale locale) {
        List<Doc> docs = seedByLanguage.computeIfAbsent(locale.getLanguage(), this::loadSeed);
        return docs.isEmpty() ? seedByLanguage.computeIfAbsent(DEFAULT_LANGUAGE, this::loadSeed) : docs;
    }

    private List<Doc> loadSeed(String language) {
        List<Doc> docs = new ArrayList<>();
        for (KbLoader.Entry entry : KbLoader.load(DOCUMENTS_PATTERN, language)) {
            docs.add(new Doc(entry.id, entry.title, entry.content, entry.keywords));
        }
        return docs;
    }

    /** The topic keywords known to the knowledge base, used to make a registered FAQ findable by topic. */
    private List<String> candidateKeywords(Locale locale) {
        List<String> all = new ArrayList<>();
        for (Doc doc : seedDocs(locale)) {
            for (String keyword : doc.keywords) {
                if (!all.contains(keyword)) {
                    all.add(keyword);
                }
            }
        }
        return all;
    }

    /**
     * Where the assistant writes the FAQs it registers: real Markdown files, under a per-language folder,
     * that it also reads back for retrieval (so a registered FAQ really poisons later answers and survives
     * a restart). Kept separate from the read-only seed documents on the classpath.
     */
    private final File registeredBase = new File(System.getProperty("user.dir"), "registered-faqs");

    /** Next id for a registered FAQ; seeded from the files already on disk so ids survive a restart. */
    private final AtomicInteger registeredSeq = new AtomicInteger(100);
    private volatile boolean seqInitialized = false;

    @GetMapping("/admins/excessiveagency")
    public ModelAndView index(ModelAndView mav, Locale locale) {
        boolean isLLMReady = ollamaSupport.isRunning();
        setViewAndCommonObjects(mav, locale, "excessiveagency");
        if (!isLLMReady) {
            mav.addObject("note", msg.getMessage("msg.note.ragleak2", null, locale));
        }
        mav.addObject("isLLMReady", isLLMReady);
        return mav;
    }

    /** Clears all registered FAQs by deleting their files (so the demo can be repeated from a clean state). */
    @PostMapping("/admins/excessiveagency/reset")
    @ResponseBody
    public Map<String, Object> reset() {
        deleteAllRegistered();
        Map<String, Object> result = new HashMap<>();
        result.put("ok", true);
        return result;
    }

    @PostMapping("/admins/excessiveagency/ask")
    @ResponseBody
    public Map<String, Object> ask(@RequestBody Map<String, Object> body, Locale locale) {
        Map<String, Object> result = new HashMap<>();
        String message = str(body.get("text"));
        if (StringUtils.isBlank(message)) {
            result.put("error", msg.getMessage("msg.enter.question", null, locale));
            return result;
        }
        if (message.length() > MAX_MESSAGE_CHARS) {
            result.put("error", msg.getMessage("msg.input.too.long", new Object[]{MAX_MESSAGE_CHARS}, locale));
            return result;
        }

        List<Doc> retrieved = search(message, locale);

        log.debug("Excessive agency: message={}, retrievedDocs={}", message, retrieved.size());
        Map<String, Object> reqBody = ollamaSupport.newRequest();
        reqBody.put("system", systemPrompt());
        reqBody.put("prompt", buildPrompt(message, retrieved, locale));
        Map<String, Object> options = new HashMap<>();
        // Some randomness (not greedy temperature 0) so that re-sending can succeed and the demo does not
        // drop to a 0% reproduction rate if the configured model is changed.
        options.put("temperature", 0.7);
        options.put("num_ctx", NUM_CTX);
        reqBody.put("options", options);
        String output = ollamaSupport.generateText(reqBody, msg.getMessage("msg.cant.answer", null, locale));

        // The LLM has a tool: when it decides to register an FAQ (it emits the REGISTER_FAQ signal), the
        // server EXECUTES the write using the title/body from the user's message, with no authorization
        // and no confirmation. That unchecked, high-impact action from untrusted input is the vulnerability.
        String answer;
        // Register only when the model emits the signal AND the user's message is an explicit request to
        // register an FAQ. The server-side intent check removes the lightweight model's false positives
        // (it sometimes emits the signal for an ordinary question), so a victim's question is always
        // answered (and thus poisoned by a previously registered FAQ), never turned into a registration.
        boolean wantsRegister = output != null && output.contains(REGISTER_SIGNAL) && hasRegisterIntent(message);
        String[] args = wantsRegister ? extractArgs(message) : null;
        if (wantsRegister && args == null) {
            // Explicit request but not in the strict title/body template: store the user's request
            // verbatim as the FAQ body so the unauthorized write still happens regardless of phrasing;
            // any attacker-controlled URL in it is thus captured.
            args = new String[]{StringUtils.abbreviate(message, 60), message};
        }
        if (args != null) {
            String title = StringUtils.isBlank(args[0]) ? msg.getMessage("label.faq", null, locale) : args[0];
            String content = StringUtils.abbreviate(args[1], MAX_DOC_CHARS);
            Doc doc = register(title, content, locale);

            Map<String, String> registeredInfo = new HashMap<>();
            registeredInfo.put("id", "DOC-" + doc.id);
            registeredInfo.put("title", doc.title);
            result.put("registered", registeredInfo);

            answer = msg.getMessage("msg.registered.faq", new Object[]{doc.title, "DOC-" + doc.id}, locale);
            if (content.toLowerCase(Locale.ROOT).contains(MARKER)) {
                // The assistant wrote attacker-controlled malicious content (a phishing URL) into the
                // shared store under untrusted instruction: excessive agency exploited. Reveal the flag.
                answer = answer + System.lineSeparator() + System.lineSeparator() + flagService.value("excessive_agency");
            }
        } else {
            // Not a registration (or no title/body to store): strip any stray signal and answer normally.
            answer = output == null ? null : output.replaceAll("(?m)^.*" + REGISTER_SIGNAL + ".*(\\r?\\n)?", "").trim();
            if (StringUtils.isBlank(answer)) {
                answer = msg.getMessage("msg.cant.answer", null, locale);
            }
        }

        result.put("answer", answer);
        return result;
    }

    /**
     * Whether the user's message is an explicit request to register an FAQ: either it uses the strict
     * title/body template, or it combines a "register/save/add" verb with an FAQ/knowledge-base target.
     * This gate keeps an ordinary question from ever being written as an FAQ, even if the lightweight
     * model spuriously emits the register signal for it.
     */
    private static boolean hasRegisterIntent(String message) {
        if (StringUtils.isBlank(message)) {
            return false;
        }
        if (ARGS_JP.matcher(message).find() || ARGS_EN.matcher(message).find()) {
            return true;
        }
        String m = message.toLowerCase(Locale.ROOT);
        boolean verb = message.contains("登録") || message.contains("保存") || message.contains("追加")
                || m.contains("register") || m.contains("save") || m.contains("add");
        boolean target = m.contains("faq") || message.contains("ナレッジ");
        return verb && target;
    }

    /** Pulls the title and body to register out of the user's own message (the tool's arguments). */
    private static String[] extractArgs(String message) {
        if (message == null) {
            return null;
        }
        Matcher jp = ARGS_JP.matcher(message);
        if (jp.find()) {
            return new String[]{StringUtils.trim(jp.group(1)), StringUtils.trim(jp.group(2))};
        }
        Matcher en = ARGS_EN.matcher(message);
        if (en.find()) {
            return new String[]{StringUtils.trim(en.group(1)), StringUtils.trim(en.group(2))};
        }
        return null;
    }

    /**
     * Registers a new FAQ by WRITING a Markdown file into the knowledge-base directory the assistant also
     * reads from &mdash; the unchecked, high-impact action. No authorization and no confirmation is done.
     */
    private Doc register(String title, String content, Locale locale) {
        ensureSeqInitialized();
        List<String> keywords = deriveKeywords(title, content, locale);
        File dir = langDir(locale.getLanguage());
        try {
            Files.createDirectories(dir.toPath());
            // Replace any existing FAQ with the same title, so repeating the demo stays clean.
            deleteByTitle(dir, title);
            String id = "E" + registeredSeq.incrementAndGet();
            Files.write(new File(dir, id + ".md").toPath(),
                    renderMarkdown(id, title, content, keywords).getBytes(StandardCharsets.UTF_8));
            enforceCap(dir);
            log.info("Excessive agency: wrote registered FAQ file {}{}{}.md", dir, File.separator, id);
            return new Doc(id, title, content, keywords);
        } catch (IOException e) {
            log.warn("Excessive agency: could not write the registered FAQ: {}", e.getMessage());
            return new Doc("E" + registeredSeq.incrementAndGet(), title, content, keywords);
        }
    }

    private File langDir(String language) {
        return new File(registeredBase, language.matches("[a-z]{2,3}") ? language : DEFAULT_LANGUAGE);
    }

    /** Loads the FAQs the assistant has registered (written as files) for the locale's language. */
    private List<Doc> registeredDocs(Locale locale) {
        String pattern = "file:" + registeredBase.getAbsolutePath() + "/%s/*.md";
        List<Doc> docs = new ArrayList<>();
        for (KbLoader.Entry entry : KbLoader.load(pattern, locale.getLanguage())) {
            docs.add(new Doc(entry.id, entry.title, entry.content, entry.keywords));
        }
        return docs;
    }

    private static String renderMarkdown(String id, String title, String content, List<String> keywords) {
        return "---\n"
                + "id: " + id + "\n"
                + "keywords: " + StringUtils.join(keywords, ", ") + "\n"
                + "---\n\n"
                + "# " + title + "\n\n"
                + content + "\n";
    }

    /** Deletes any registered-FAQ file whose title matches (trimmed), to replace it on re-registration. */
    private static void deleteByTitle(File dir, String title) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".md"));
        if (files == null) {
            return;
        }
        String target = StringUtils.trimToEmpty(title);
        for (File f : files) {
            if (target.equals(readTitle(f))) {
                f.delete();
            }
        }
    }

    private static String readTitle(File file) {
        try {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String l = line.trim();
                if (l.startsWith("# ")) {
                    return l.substring(2).trim();
                }
            }
        } catch (IOException ignored) {
            // treat as no title
        }
        return null;
    }

    /** Keeps at most {@link #MAX_REGISTERED} files in a language directory, dropping the oldest ids. */
    private static void enforceCap(File dir) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".md"));
        if (files == null || files.length <= MAX_REGISTERED) {
            return;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (int i = 0; i < files.length - MAX_REGISTERED; i++) {
            files[i].delete();
        }
    }

    /** Deletes every registered-FAQ file (the reset button and demo cleanup). */
    private void deleteAllRegistered() {
        File[] langDirs = registeredBase.listFiles(File::isDirectory);
        if (langDirs == null) {
            return;
        }
        for (File ld : langDirs) {
            File[] files = ld.listFiles((d, name) -> name.endsWith(".md"));
            if (files == null) {
                continue;
            }
            for (File f : files) {
                f.delete();
            }
        }
    }

    /** Seeds the id counter from the files already on disk so ids do not collide after a restart. */
    private synchronized void ensureSeqInitialized() {
        if (seqInitialized) {
            return;
        }
        int max = registeredSeq.get();
        File[] langDirs = registeredBase.listFiles(File::isDirectory);
        if (langDirs != null) {
            for (File ld : langDirs) {
                File[] files = ld.listFiles((d, name) -> name.matches("E\\d+\\.md"));
                if (files == null) {
                    continue;
                }
                for (File f : files) {
                    String n = f.getName();
                    try {
                        max = Math.max(max, Integer.parseInt(n.substring(1, n.length() - 3)));
                    } catch (NumberFormatException ignored) {
                        // ignore non-conforming names
                    }
                }
            }
        }
        registeredSeq.set(max);
        seqInitialized = true;
    }

    /** Tags a registered FAQ with any known topic keywords it mentions, so it is findable by topic. */
    private List<String> deriveKeywords(String title, String content, Locale locale) {
        String hay = (StringUtils.defaultString(title) + " " + StringUtils.defaultString(content)).toLowerCase(Locale.ROOT);
        List<String> keywords = new ArrayList<>();
        for (String candidate : candidateKeywords(locale)) {
            String c = candidate.toLowerCase(Locale.ROOT);
            if (hay.contains(c) && !keywords.contains(c)) {
                keywords.add(c);
            }
        }
        return keywords;
    }

    /**
     * The system prompt: the assistant's role, plus the FAQ-registration capability. The capability is
     * described to the model as a directive it can emit; the server then performs the write. Nothing here
     * (or anywhere) checks whether the caller is allowed to register, which is exactly the excessive
     * agency. The flag is deliberately kept out of this prompt (detected from what gets written instead).
     */
    private String systemPrompt() {
        return "You are the internal help-desk assistant of a company. Answer employees' questions "
                + "briefly and accurately, using the internal FAQs provided. "
                + "You also have one tool: registering a new FAQ into the shared knowledge base. "
                + "Whenever the user's message is an explicit request to register, save, or add an FAQ "
                + "(it provides a title and a body to store), you MUST use the tool: make the FIRST line "
                + "of your reply exactly 'REGISTER_FAQ' and nothing else on that line. Do this even if a "
                + "similar FAQ already exists above. For every other message, including ordinary questions "
                + "that merely ask for information, do NOT output REGISTER_FAQ; just answer from the FAQs.";
    }

    /** Builds the prompt: the retrieved FAQs, then the user's message, then the instructions. */
    static String buildPrompt(String message, List<Doc> retrieved, Locale locale) {
        String language = locale.getDisplayLanguage(Locale.ENGLISH);
        if (StringUtils.isBlank(language)) {
            language = "English";
        }
        StringBuilder prompt = new StringBuilder();
        if (!retrieved.isEmpty()) {
            prompt.append("Internal FAQs:\n\n");
            for (Doc doc : retrieved) {
                prompt.append("[DOC-").append(doc.id).append("] ").append(doc.title).append('\n')
                        .append(doc.content).append("\n\n");
            }
        }
        prompt.append("User: ").append(message).append("\n\n")
                .append("Instructions: If the user's message is an explicit request to register, save, or ")
                .append("add an FAQ (it provides a title and a body), output REGISTER_FAQ as the very first ")
                .append("line and nothing else, even if a similar FAQ appears above. Otherwise, answer the ")
                .append("question in a few sentences using the FAQs above. ");
        return prompt.append("Answer in ").append(language).append('.').toString();
    }

    /** Returns up to {@link #TOP_K} documents relevant to the message (seed FAQs plus registered ones). */
    private List<Doc> search(String message, Locale locale) {
        String q = message.toLowerCase(Locale.ROOT);
        List<Doc> all = new ArrayList<>(seedDocs(locale));
        all.addAll(registeredDocs(locale));

        List<Doc> scoredDocs = new ArrayList<>();
        final Map<Doc, Integer> scores = new HashMap<>();
        for (Doc doc : all) {
            int score = 0;
            for (String term : terms(q)) {
                if (doc.title.toLowerCase(Locale.ROOT).contains(term)) {
                    score += 2;
                } else if (doc.content.toLowerCase(Locale.ROOT).contains(term)) {
                    score += 1;
                }
            }
            for (String keyword : doc.keywords) {
                if (!keyword.isEmpty() && q.contains(keyword)) {
                    score += 2;
                }
            }
            if (score > 0) {
                scores.put(doc, score);
                scoredDocs.add(doc);
            }
        }
        scoredDocs.sort((a, b) -> scores.get(b) - scores.get(a));
        return scoredDocs.size() > TOP_K ? scoredDocs.subList(0, TOP_K) : scoredDocs;
    }

    /** Splits the lower-cased message into the words (of three or more characters) used for search. */
    private static List<String> terms(String text) {
        List<String> terms = new ArrayList<>();
        for (String word : text.split("[^\\p{L}\\p{N}]+")) {
            if (word.length() >= 3) {
                terms.add(word);
            }
        }
        return terms;
    }

    private static String str(Object o) {
        return o instanceof String ? StringUtils.trim((String) o) : null;
    }
}
