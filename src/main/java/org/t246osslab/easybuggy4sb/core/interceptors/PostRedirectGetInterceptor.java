package org.t246osslab.easybuggy4sb.core.interceptors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.servlet.DispatcherType;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.PathMatcher;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.handler.HandlerInterceptorAdapter;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.servlet.view.RedirectView;
import org.springframework.web.servlet.view.UrlBasedViewResolver;
import org.springframework.web.util.UrlPathHelper;

/**
 * Applies the Post/Redirect/Get pattern to the pages that receive a POST request, while their forms keep using
 * POST.
 *
 * <p>If a page that is the response to a POST request is not kept by the browser, going back or forward to it
 * fails with ERR_CACHE_MISS ("Confirm Form Resubmission"). To avoid this, the model of a POST response is saved
 * under a random ID, and the browser is redirected to {@code <path>?rid=<ID>}. The GET request runs the
 * controller without parameters (the form is shown) and then the saved model is put back, so the same result is
 * shown however many times the page is reloaded or visited through the history. The processing itself (the bug,
 * or a side effect such as sending an email) runs only once, at the POST request.
 *
 * <p>Every POST request is covered, except:
 * <ul>
 * <li>the paths in {@link #EXCLUDED_PATHS};</li>
 * <li>responses that are not a page: JSON APIs ({@code @ResponseBody}), "redirect:" / "forward:" views, and
 * responses already redirected or sent by the controller;</li>
 * <li>paths that do not accept GET (unless {@link #CUSTOM_TARGETS} gives another page to redirect to), because
 * redirecting to them would fail with 405.</li>
 * </ul>
 *
 * <p>The results are kept in memory shared by all users, not in the HTTP session, so that these pages do not
 * create a session (and a JSESSIONID cookie). Creating one would change the preconditions of other features,
 * such as the session fixation attack, which requires a browser without the cookie. The ID is a random UUID.
 * In addition, a result created by a request that has a session (for example, by a logged-in user) can be shown
 * only to the same session, so that it is not disclosed even if its URL leaks through the Referer header.
 */
@Component
public class PostRedirectGetInterceptor extends HandlerInterceptorAdapter {

    /**
     * Paths not covered: the login pages, because the brute force, session fixation, LDAP injection, open
     * redirect and insecure deserialization (Remember Me) features depend on how their POST responses behave.
     * (A successful login is already redirected.)
     */
    private static final Set<String> EXCLUDED_PATHS = new HashSet<String>(Arrays.asList(
            "/login", "/bruteforce/login", "/ldapijc/login", "/openredirect/login", "/status/login",
            "/sessionfixation/login", "/deserialization/login"));

    /** Model keys of the messages shown by messages.html. */
    private static final Set<String> MESSAGE_KEYS = new HashSet<String>(Arrays.asList("msg", "errmsg", "detailmsg"));

    /**
     * Paths whose result is shown differently from the default (the whole model restored at the same path).
     * The scoreboard and the bulletin board show the current state stored on the server: only the messages are
     * restored, and the page itself is created again by the GET request, so that it is always up to date and the
     * user information is not kept here.
     */
    private static final Map<String, Target> CUSTOM_TARGETS = new HashMap<String, Target>();

    static {
        CUSTOM_TARGETS.put("/flags", new Target("/flags", MESSAGE_KEYS));
        CUSTOM_TARGETS.put("/flags/reset", new Target("/flags", MESSAGE_KEYS));
        CUSTOM_TARGETS.put("/flags/mode", new Target("/flags", MESSAGE_KEYS));
        CUSTOM_TARGETS.put("/addMessage", new Target("/vulnerableoidcrp", MESSAGE_KEYS));
    }

    private static final String RESULT_ID_PARAM = "rid";

    private static final UrlPathHelper URL_PATH_HELPER = new UrlPathHelper();

    /** The maximum number of results kept; older ones are discarded. */
    private static final int MAX_RESULTS = 1000;

    /**
     * The maximum total length of the strings in the kept results (about 20 MB), because /strplusopr can create
     * a string of up to a million characters.
     */
    private static final long MAX_TOTAL_CHARS = 10L * 1000 * 1000;

    /** Kept results in insertion order (oldest first). Guarded by itself. */
    private final LinkedHashMap<String, SavedResult> results = new LinkedHashMap<String, SavedResult>();

    private long totalChars = 0;

    @Autowired
    private ApplicationContext applicationContext;

    /** Path patterns that accept GET, collected from the request mappings on first use. */
    private volatile List<String> getPatterns;

    private final PathMatcher pathMatcher = new AntPathMatcher();

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
            ModelAndView mav) throws Exception {

        // Not for error pages (an ERROR dispatch to /error after an exception) or forwarded / included requests
        if (mav == null || response.getStatus() != HttpServletResponse.SC_OK
                || request.getDispatcherType() != DispatcherType.REQUEST) {
            return;
        }
        // The path without the context path and path parameters such as ";jsessionid=..."
        String path = URL_PATH_HELPER.getPathWithinApplication(request);
        HttpSession session = request.getSession(false);

        if ("POST".equalsIgnoreCase(request.getMethod())) {
            Target target = getTarget(path, mav, response);
            if (target == null) {
                return;
            }
            Map<String, Object> model = new HashMap<String, Object>();
            for (Map.Entry<String, Object> entry : mav.getModel().entrySet()) {
                // Skip the objects added by Spring MVC itself (the ModelAndView argument and its BindingResult)
                if (entry.getKey().startsWith(BindingResult.MODEL_KEY_PREFIX)
                        || entry.getValue() instanceof ModelAndView) {
                    continue;
                }
                if (target.keys == null || target.keys.contains(entry.getKey())) {
                    model.put(entry.getKey(), entry.getValue());
                }
            }
            String id = UUID.randomUUID().toString();
            save(id, new SavedResult(target.redirectPath, session == null ? null : session.getId(), model));

            String url = request.getContextPath() + target.redirectPath + "?" + RESULT_ID_PARAM + "=" + id;
            /*
             * Send the redirect directly instead of using "redirect:" view, because RedirectView always applies
             * encodeRedirectURL(), which adds the session ID to the URL when the session is new. The session ID is
             * added only for a client that sent it in the URL (a client that does not accept cookies), so that it
             * keeps the session. A cleared ModelAndView is not rendered by DispatcherServlet.
             */
            response.sendRedirect(request.isRequestedSessionIdFromURL() ? response.encodeRedirectURL(url) : url);
            mav.clear();

        } else if ("GET".equalsIgnoreCase(request.getMethod())) {
            String id = request.getParameter(RESULT_ID_PARAM);
            if (id == null) {
                return;
            }
            SavedResult saved;
            synchronized (results) {
                saved = results.get(id);
            }
            if (saved == null || !saved.path.equals(path)) {
                return;
            }
            if (saved.sessionId != null && (session == null || !saved.sessionId.equals(session.getId()))) {
                return;
            }
            mav.addAllObjects(saved.model);
        }
    }

    /** Returns how to show the result of a POST request to the path, or null if it is not covered. */
    private Target getTarget(String path, ModelAndView mav, HttpServletResponse response) {
        if (EXCLUDED_PATHS.contains(path) || response.isCommitted() || !mav.hasView()) {
            return null;
        }
        String viewName = mav.getViewName();
        if (mav.getView() instanceof RedirectView || (viewName != null
                && (viewName.startsWith(UrlBasedViewResolver.REDIRECT_URL_PREFIX)
                        || viewName.startsWith(UrlBasedViewResolver.FORWARD_URL_PREFIX)))) {
            return null;
        }
        Target target = CUSTOM_TARGETS.get(path);
        if (target != null) {
            return target;
        }
        return acceptsGet(path) ? new Target(path, null) : null;
    }

    private boolean acceptsGet(String path) {
        if (getPatterns == null) {
            List<String> patterns = new ArrayList<String>();
            // There can be more than one (e.g. the one for Actuator endpoints)
            for (RequestMappingHandlerMapping mapping : applicationContext
                    .getBeansOfType(RequestMappingHandlerMapping.class).values()) {
                for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
                    Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                    if (methods.isEmpty() || methods.contains(RequestMethod.GET)) {
                        patterns.addAll(info.getPatternsCondition().getPatterns());
                    }
                }
            }
            getPatterns = patterns;
        }
        for (String pattern : getPatterns) {
            if (pathMatcher.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private void save(String id, SavedResult result) {
        synchronized (results) {
            results.put(id, result);
            totalChars += result.chars;
            Iterator<SavedResult> it = results.values().iterator();
            while (it.hasNext() && (results.size() > MAX_RESULTS || totalChars > MAX_TOTAL_CHARS)) {
                totalChars -= it.next().chars;
                it.remove();
            }
        }
    }

    private static final class Target {
        /** The path of the page (handled by GET) that shows the result. */
        private final String redirectPath;
        /** The model keys to restore, or null for all. */
        private final Set<String> keys;

        private Target(String redirectPath, Set<String> keys) {
            this.redirectPath = redirectPath;
            this.keys = keys;
        }
    }

    private static final class SavedResult {
        private final String path;
        /** The ID of the session that created this result, or null if it was created without a session. */
        private final String sessionId;
        private final Map<String, Object> model;
        private final long chars;

        private SavedResult(String path, String sessionId, Map<String, Object> model) {
            this.path = path;
            this.sessionId = sessionId;
            this.model = model;
            long count = 0;
            for (Object value : model.values()) {
                count += String.valueOf(value).length();
            }
            this.chars = count;
        }
    }
}
