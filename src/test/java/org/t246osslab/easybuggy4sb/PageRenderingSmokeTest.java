package org.t246osslab.easybuggy4sb;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

/**
 * Cross-cutting smoke test: every page that can be rendered without an external
 * service returns HTTP 200 and its Thymeleaf template parses. Each page is
 * requested with GET and no parameters, so only the form renders and no
 * side-effecting action runs (every one of these controllers guards its action
 * on a non-blank parameter).
 *
 * <p>Because the templates use the strict XHTML mode, a stray raw {@code <} in
 * an attribute expression (as happened in {@code status.html}) breaks parsing
 * with a 500 at request time; this test catches that class of regression across
 * most of the application at low cost. It is intentionally organised by concern
 * (rendering) rather than per vulnerability, since it spans every feature; the
 * behaviour of an individual vulnerability lives in its own test class (e.g.
 * {@link SqlInjectionTest}, {@link XssTest}, {@link MassAssignmentTest}).
 *
 * <p>Deliberately excluded:
 * <ul>
 * <li>OpenID Connect pages ({@code /vulnerableoidcrp}, {@code /callback}, ...) —
 * need Keycloak;</li>
 * <li>the AI pages' {@code ask}/{@code respond}/{@code translate} actions — need
 * the local LLM (their GET form pages are included, as they render with a
 * "LLM not available" note);</li>
 * <li>the mail-send and OS-command actions — only their GET forms are hit;</li>
 * <li>the {@code troubles} / {@code performance} / {@code errors} /
 * {@code exceptions} packages — these intentionally crash, hang or exhaust the
 * JVM, so running them in-process is unsafe.</li>
 * </ul>
 */
public class PageRenderingSmokeTest extends AbstractWebTest {

    /** Pages reachable without logging in. */
    private static final String[] PUBLIC_PAGES = {
            "/",
            "/login",
            "/xpathijc/login",            // XPath injection (login)
            "/ldapijc/login",             // LDAP injection (login)
            "/openredirect/login",        // Open redirect (login)
            "/bruteforce/login",          // Brute force (login)
            "/status/login",              // HTTP (basic) login
            "/sessionfixation/login",     // Session fixation (login)
            "/massassignment",            // Mass assignment (registration)
            "/sqlijc",                    // SQL injection
            "/xss",                       // Cross-site scripting
            "/codeijc",                   // Code injection (JavaScript engine)
            "/elijc",                     // Expression language (OGNL) injection
            "/commandijc",                // OS command injection (form only; no command run)
            "/nullbyteijct",              // Null byte injection
            "/mailheaderijct",            // Mail header injection (form only; no mail sent)
            "/emailvalidation",           // Email validation ReDoS (form only; safe input)
            "/promptinjection",           // Prompt injection (form; LLM not required to render)
            "/systempromptleak",          // System prompt leakage (form; LLM not required)
            "/unintendedfiledisclosure",  // Sensitive information disclosure
            "/ureupload",                 // Unrestricted extension upload
            "/ursupload",                 // Unrestricted size upload
            "/slowre",                    // Delay due to regex parsing (form only; no regex evaluated)
    };

    /** Pages that require a login (reached here as an administrator). */
    private static final String[] ADMIN_PAGES = {
            "/admins/main",
            "/serverinfo",
            "/admins/status",         // MITM / server status
            "/admins/csrf",           // Cross-site request forgery
            "/admins/clickjacking",   // Clickjacking
            "/admins/cssinject",      // CSS injection
            "/admins/seshj",          // Session hijacking (page renders; attack needs attacker app)
            "/admins/ragleak",        // Broken access control in RAG (form; LLM not required)
            "/admins/denialofwallet", // Denial of wallet (form; LLM not required)
    };

    @Test
    public void publicPagesRender() throws Exception {
        for (String url : PUBLIC_PAGES) {
            mockMvc.perform(httpsGet(url))
                    .andExpect(status().isOk());
        }
    }

    @Test
    public void adminPagesRender() throws Exception {
        MockHttpSession session = login("admin", "password");
        for (String url : ADMIN_PAGES) {
            mockMvc.perform(httpsGet(url).session(session))
                    .andExpect(status().isOk());
        }
    }
}
