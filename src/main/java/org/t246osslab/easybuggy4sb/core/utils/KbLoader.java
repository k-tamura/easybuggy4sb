package org.t246osslab.easybuggy4sb.core.utils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Loads knowledge-base documents for the RAG demo pages from Markdown files on the classpath, so that
 * the document text is not hard-coded in the controllers and is served in the user's language. Files
 * live under {@code <dir>/<language>/*.md}; each starts with a front matter between {@code ---} lines
 * (at least {@code id}, and optional comma-separated {@code keywords}), followed by a {@code # title}
 * line and the content. This mirrors the loader of {@code RagAccessControlController}, minus the
 * per-document owner, and is shared by the pages that do not need access control on the documents.
 */
public final class KbLoader {

    private static final Logger log = LoggerFactory.getLogger(KbLoader.class);

    private KbLoader() {
    }

    /** One loaded knowledge-base document. */
    public static final class Entry {
        public final String id;
        public final String title;
        public final String content;
        public final List<String> keywords;

        public Entry(String id, String title, String content, List<String> keywords) {
            this.id = id;
            this.title = title;
            this.content = content;
            this.keywords = keywords;
        }
    }

    /**
     * Loads the documents of a language from the classpath. {@code pattern} is a {@code classpath*:}
     * glob with a single {@code %s} for the language (e.g. {@code "classpath*:rag/kb/%s/*.md"}).
     * Returns an empty list when the language is invalid or has no documents, so the caller can fall
     * back to another language.
     */
    public static List<Entry> load(String pattern, String language) {
        List<Entry> docs = new ArrayList<>();
        if (language == null || !language.matches("[a-z]{2,3}")) {
            return docs;
        }
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources(String.format(pattern, language));
            Arrays.sort(resources, Comparator.comparing(r -> String.valueOf(r.getFilename())));
            for (Resource resource : resources) {
                Entry entry = parse(resource);
                if (entry != null) {
                    docs.add(entry);
                } else {
                    log.warn("KB: ignored an invalid document: {}", resource);
                }
            }
        } catch (IOException e) {
            log.warn("KB: could not load the documents ({}): {}", language, e.getMessage());
            log.debug("Exception occurs: ", e);
        }
        log.info("KB: loaded {} document(s) for language '{}' from {}", docs.size(), language, pattern);
        return docs;
    }

    private static Entry parse(Resource resource) throws IOException {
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
                    content.append(content.length() > 0 ? "\n" : "").append(line);
                }
            }
        }
        String id = meta.get("id");
        if (StringUtils.isBlank(id) || StringUtils.isBlank(title) || content.length() == 0) {
            return null;
        }
        return new Entry(id, title, content.toString(), splitKeywords(meta.get("keywords")));
    }

    /** Splits a comma-separated keyword list into lower-cased, non-empty items. */
    private static List<String> splitKeywords(String list) {
        List<String> items = new ArrayList<>();
        if (list != null) {
            for (String item : list.split(",")) {
                String trimmed = item.trim().toLowerCase(Locale.ROOT);
                if (!trimmed.isEmpty()) {
                    items.add(trimmed);
                }
            }
        }
        return items;
    }
}
