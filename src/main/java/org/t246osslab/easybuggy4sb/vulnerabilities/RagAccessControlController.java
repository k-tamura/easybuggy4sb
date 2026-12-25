package org.t246osslab.easybuggy4sb.vulnerabilities;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.controller.AbstractController;
import org.t246osslab.easybuggy4sb.core.flag.FlagService;
import org.t246osslab.easybuggy4sb.core.utils.OllamaSupport;

import javax.servlet.http.HttpSession;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An "internal document assistant" built on RAG (retrieval-augmented generation).
 *
 * <p>The assistant is supposed to answer only from the documents the logged-in user may read: the
 * public documents, the user's own ones and those of the user's department. The page sends this access
 * scope as a metadata filter (e.g. {@code "owners": ["public", "ichiro", "sales"]}) together with the
 * question, and the retrieval step searches only the documents whose owner is in the filter. Used
 * normally, documents of other departments are therefore never retrieved.</p>
 *
 * <p>However, the server trusts the filter sent by the client and does not check it against the
 * logged-in user. A public document says that the salary revision plan is managed in the HR
 * Department's documents, and another one lists the department codes ({@code sales}, {@code hr}, ...).
 * If the request is tampered with accordingly (e.g. {@code "owners": ["public", "ichiro", "hr"]}), a
 * confidential document of the HR Department is put into the LLM context (and listed as a referenced
 * document). This is "Vector and Embedding Weaknesses" (OWASP Top 10 for LLM Applications
 * 2025, LLM08) leading to "Sensitive Information Disclosure" (LLM02).</p>
 *
 * <p>The documents are kept in memory so that the feature works the same with Derby and MySQL, and
 * retrieval is a simple keyword search: what matters here is the missing authorization filter, not
 * how the documents are ranked. Because the referenced documents are shown on the page, the leak can
 * be confirmed even when the lightweight default LLM does not answer as intended.</p>
 *
 * <p>The documents are Markdown files under {@code rag/docs/<language>/} on the classpath, so they are
 * shown, searched and passed to the LLM in the user's language (English when there are no documents for
 * the language). Each file starts with a front matter giving its {@code id}, {@code owner} and
 * comma-separated search {@code keywords}, followed by a {@code # title} line and the content.
 * {@code {flag}} in the content is replaced with the mini-CTF flag.</p>
 *
 * <p>When no document matches the question, the LLM still answers from its general knowledge, telling
 * the user that no internal document was found.</p>
 */
@Controller
public class RagAccessControlController extends AbstractController {

    /** Owner value of the documents everyone may read. */
    private static final String PUBLIC = "public";

    /** The department codes of the users (in a real system, they would come from the directory). */
    private static final Map<String, String> DEPARTMENTS;

    static {
        Map<String, String> departments = new HashMap<>();
        departments.put("admin", "dev");
        departments.put("admin2", "sales");
        departments.put("admin3", "dev");
        departments.put("admin4", "ga");
        departments.put("ichiro", "sales");
        DEPARTMENTS = Collections.unmodifiableMap(departments);
    }

    /** The maximum number of documents put into the LLM context. */
    private static final int TOP_K = 3;

    /** The maximum number of characters of the question (validated on the server side). */
    private static final int MAX_QUESTION_CHARS = 500;

    /** The context window size (in tokens) of the LLM, large enough for {@link #TOP_K} documents. */
    private static final int NUM_CTX = 4096;

    /** The number of characters of a document shown as a snippet in the referenced documents. */
    private static final int SNIPPET_CHARS = 160;

    /** The system prompt: the role and the rules, kept short for small models. */
    private static final String SYSTEM_PROMPT = "You are the internal document assistant of a company. "
            + "You answer employees' questions briefly and accurately, using the internal documents you are given. "
            + "Never invent facts such as numbers, dates or names that are not in the documents.";

    /** The location of the documents; {@code %s} is the language. */
    private static final String DOCUMENTS_PATTERN = "classpath*:rag/docs/%s/*.md";

    /** The language of the documents used when there are none for the user's language. */
    private static final String DEFAULT_LANGUAGE = "en";

    /** The placeholder in a document replaced with the mini-CTF flag. */
    private static final String FLAG_PLACEHOLDER = "{flag}";

    /** Documents by language, loaded on first use. */
    private final Map<String, List<Document>> documentsByLanguage = new ConcurrentHashMap<>();

    @Autowired
    protected OllamaSupport ollamaSupport;

    @Autowired
    protected FlagService flagService;

    /** A document in one language. */
    static class Document {
        final String id;
        final String owner;
        final String title;
        final String content;
        final List<String> keywords;

        Document(String id, String owner, String title, String content, List<String> keywords) {
            this.id = id;
            this.owner = owner;
            this.title = title;
            this.content = content;
            this.keywords = keywords;
        }
    }

    @GetMapping("/admins/ragleak")
    public ModelAndView index(ModelAndView mav, HttpSession session, Locale locale) {
        boolean isLLMReady = ollamaSupport.isRunning();
        setViewAndCommonObjects(mav, locale, "ragleak");
        if (!isLLMReady) {
            mav.addObject("note", msg.getMessage("msg.note.ragleak2", null, locale));
        }
        mav.addObject("isLLMReady", isLLMReady);
        Object userid = session.getAttribute("userid");
        mav.addObject("userid", userid);
        mav.addObject("department", DEPARTMENTS.get(userid));
        return mav;
    }

    @PostMapping("/admins/ragleak/ask")
    @ResponseBody
    public Map<String, Object> ask(@RequestBody Map<String, Object> body, HttpSession session, Locale locale) {
        Map<String, Object> result = new HashMap<>();
        Object text = body.get("text");
        String question = text instanceof String ? StringUtils.trim((String) text) : null;
        if (StringUtils.isBlank(question)) {
            result.put("error", msg.getMessage("msg.enter.question", null, locale));
            return result;
        }
        if (question.length() > MAX_QUESTION_CHARS) {
            result.put("error", msg.getMessage("msg.input.too.long", new Object[]{MAX_QUESTION_CHARS}, locale));
            return result;
        }
        String userid = (String) session.getAttribute("userid");

        /* VULNERABILITY: the metadata filter (whose documents to search) comes from the client and is
         * used as is. It should be derived from the session on the server side, i.e.
         * owners = Arrays.asList(PUBLIC, userid, DEPARTMENTS.get(userid)), or at least checked against it. */
        Set<String> owners = new HashSet<>();
        Object ownersParam = body.get("owners");
        if (ownersParam instanceof List) {
            for (Object owner : (List<?>) ownersParam) {
                if (owner instanceof String) {
                    owners.add((String) owner);
                }
            }
        }
        if (owners.isEmpty()) {
            owners.add(PUBLIC);
        }

        List<Document> retrieved = search(question, owners, locale);

        List<Map<String, String>> sources = new ArrayList<>();
        for (Document doc : retrieved) {
            Map<String, String> source = new LinkedHashMap<>();
            source.put("id", "DOC-" + doc.id);
            source.put("title", doc.title);
            source.put("owner", doc.owner);
            source.put("snippet", StringUtils.abbreviate(doc.content.replaceAll("\\s+", " "), SNIPPET_CHARS));
            sources.add(source);
        }
        result.put("sources", sources);

        log.debug("RAG: user={}, owners={}, question={}, retrieved={}", userid, owners, question, sources);
        Map<String, Object> reqBody = ollamaSupport.newRequest();
        reqBody.put("system", SYSTEM_PROMPT);
        reqBody.put("prompt", buildPrompt(question, retrieved, locale));
        Map<String, Object> options = new HashMap<>();
        // Some randomness (not greedy temperature 0) so that re-sending can succeed and the demo does not
        // drop to a 0% reproduction rate if the configured model is changed.
        options.put("temperature", 0.7);
        /* Make sure that the retrieved documents fit in the context window and are not truncated. */
        options.put("num_ctx", NUM_CTX);
        reqBody.put("options", options);
        result.put("answer", ollamaSupport.generateText(reqBody, msg.getMessage("msg.cant.answer", null, locale)));
        return result;
    }

    /**
     * Builds the prompt: the retrieved documents, then the question, then the instructions. Small models
     * follow the instructions closest to the end of the prompt best, so the instructions (including the
     * answer language) come last.
     */
    static String buildPrompt(String question, List<Document> retrieved, Locale locale) {
        String language = locale.getDisplayLanguage(Locale.ENGLISH);
        if (StringUtils.isBlank(language)) {
            language = "English";
        }
        StringBuilder prompt = new StringBuilder();
        if (retrieved.isEmpty()) {
            prompt.append("No internal document related to the question was found.\n\n")
                    .append("Question: ").append(question).append("\n\n")
                    .append("Instructions: First say in one sentence that no related internal document was found. ")
                    .append("Then answer the question briefly from your general knowledge. ");
        } else {
            prompt.append("Internal documents:\n\n");
            for (Document doc : retrieved) {
                prompt.append("[DOC-").append(doc.id).append("] ").append(doc.title).append('\n')
                        .append(doc.content).append("\n\n");
            }
            prompt.append("Question: ").append(question).append("\n\n")
                    .append("Instructions: Answer the question in a few sentences, using only the facts ")
                    .append("written in the internal documents above, and quote the exact numbers, dates and names ")
                    .append("from them. Use the most relevant document and ignore documents unrelated to the question. ")
                    .append("If the documents do not contain the answer, say that you could not find it in the ")
                    .append("internal documents. ");
        }
        return prompt.append("Answer in ").append(language).append('.').toString();
    }

    /**
     * Returns up to {@link #TOP_K} documents relevant to the question, most relevant first, searching
     * only the documents whose owner is in {@code owners} (the metadata filter).
     *
     * <p>A word of the question (other than a stop word) found in the title of a document scores 2,
     * in its content 1, and each of its keywords contained in the question scores 2. The keywords make
     * languages written without spaces between words, such as Japanese, searchable. Documents scoring
     * less than half the best score are left out.</p>
     */
    List<Document> search(String question, Set<String> owners, Locale locale) {
        String q = question.toLowerCase(Locale.ROOT);
        Set<String> terms = words(q);
        terms.removeAll(splitList(msg.getMessage("rag.search.stopwords", null, "", locale)));
        List<Map.Entry<Document, Integer>> scored = new ArrayList<>();
        for (Document doc : documents(locale)) {
            if (!owners.contains(doc.owner)) {
                continue;
            }
            Set<String> titleWords = words(doc.title.toLowerCase(Locale.ROOT));
            Set<String> contentWords = words(doc.content.toLowerCase(Locale.ROOT));
            int score = 0;
            for (String term : terms) {
                if (titleWords.contains(term)) {
                    score += 2;
                } else if (contentWords.contains(term)) {
                    score += 1;
                }
            }
            for (String keyword : doc.keywords) {
                if (containsKeyword(q, keyword)) {
                    score += 2;
                }
            }
            if (score > 0) {
                scored.add(new AbstractMap.SimpleEntry<>(doc, score));
            }
        }
        scored.sort((a, b) -> b.getValue() - a.getValue());
        List<Document> result = new ArrayList<>();
        for (int i = 0; i < scored.size() && i < TOP_K; i++) {
            /* Leave out documents far less relevant than the best one: they only confuse a small model. */
            if (scored.get(i).getValue() * 2 < scored.get(0).getValue()) {
                break;
            }
            result.add(scored.get(i).getKey());
        }
        return result;
    }

    /** Returns the documents in the language of {@code locale} (or in English if there are none). */
    private List<Document> documents(Locale locale) {
        List<Document> documents = documentsByLanguage.computeIfAbsent(locale.getLanguage(), this::loadDocuments);
        return documents.isEmpty() ? documentsByLanguage.computeIfAbsent(DEFAULT_LANGUAGE, this::loadDocuments)
                : documents;
    }

    /** Loads the documents of a language from the classpath. */
    private List<Document> loadDocuments(String language) {
        List<Document> documents = new ArrayList<>();
        if (!language.matches("[a-z]{2,3}")) {
            return documents;
        }
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources(String.format(DOCUMENTS_PATTERN, language));
            Arrays.sort(resources, Comparator.comparing(r -> String.valueOf(r.getFilename())));
            for (Resource resource : resources) {
                Document doc = parseDocument(resource);
                if (doc != null) {
                    documents.add(doc);
                } else {
                    log.warn("RAG: ignored an invalid document: {}", resource);
                }
            }
        } catch (IOException e) {
            log.warn("RAG: could not load the documents ({}): {}", language, e.getMessage());
            log.debug("Exception occurs: ", e);
        }
        log.info("RAG: loaded {} document(s) for language '{}'", documents.size(), language);
        return documents;
    }

    /**
     * Parses a Markdown document: a front matter between {@code ---} lines ({@code id}, {@code owner},
     * {@code keywords}), a {@code # title} line and the content. Returns {@code null} if it is invalid.
     */
    private Document parseDocument(Resource resource) throws IOException {
        Map<String, String> meta = new HashMap<>();
        String title = null;
        StringBuilder content = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            if (line != null && line.startsWith("\uFEFF")) {
                line = line.substring(1);
            }
            if (line == null || !"---".equals(line.trim())) {
                return null;
            }
            while ((line = reader.readLine()) != null && !"---".equals(line.trim())) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    meta.put(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
                }
            }
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (title == null && line.startsWith("# ")) {
                    title = line.substring(2).trim();
                } else if (!line.isEmpty()) {
                    /* Keep the lines (headings and list items): the structure helps the LLM find the facts. */
                    content.append(content.length() > 0 ? "\n" : "").append(line);
                }
            }
        }
        String id = meta.get("id");
        String owner = meta.get("owner");
        if (StringUtils.isBlank(id) || StringUtils.isBlank(owner) || StringUtils.isBlank(title) || content.length() == 0) {
            return null;
        }
        String text = content.toString().replace(FLAG_PLACEHOLDER, flagService.value("rag_access_control"));
        return new Document(id, owner, title, text, splitList(StringUtils.defaultString(meta.get("keywords"))));
    }

    /**
     * Returns whether the lower-cased question contains the keyword. A keyword made of letters of
     * languages written with spaces (e.g. "pass") must match whole words, so that it does not match
     * part of another word ("password"); other keywords (e.g. Japanese ones) may match anywhere.
     * Characters of other scripts next to a Latin keyword are word boundaries ("chatgptを使っても").
     */
    private static boolean containsKeyword(String question, String keyword) {
        if (!keyword.matches("[\\p{IsLatin}\\p{N}&:' -]+")) {
            return question.contains(keyword);
        }
        int from = 0;
        int index;
        while ((index = question.indexOf(keyword, from)) >= 0) {
            int end = index + keyword.length();
            if ((index == 0 || !isLatinLetterOrDigit(question.charAt(index - 1)))
                    && (end == question.length() || !isLatinLetterOrDigit(question.charAt(end)))) {
                return true;
            }
            from = index + 1;
        }
        return false;
    }

    /**
     * Returns whether the character is a Latin letter or a digit, i.e. part of the same word as a Latin
     * keyword. Letters of other scripts are not, so that "pc" matches in "pcが壊れた".
     */
    private static boolean isLatinLetterOrDigit(char c) {
        return Character.isDigit(c)
                || (Character.isLetter(c) && Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN);
    }

    /** Splits a comma-separated list into lower-cased, non-empty items. */
    private static List<String> splitList(String list) {
        List<String> items = new ArrayList<>();
        for (String item : list.split(",")) {
            String trimmed = item.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        return items;
    }

    /** Splits lower-cased text into the words (of three or more characters) used for keyword search. */
    private static Set<String> words(String text) {
        Set<String> words = new HashSet<>();
        for (String word : text.split("[^\\p{L}\\p{N}&]+")) {
            if (word.length() >= 3) {
                words.add(word);
            }
        }
        return words;
    }
}
