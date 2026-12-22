package org.t246osslab.easybuggy4sb.controller;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.ldap.AuthenticationException;
import org.springframework.ldap.core.LdapTemplate;
import org.springframework.ldap.query.LdapQuery;
import org.springframework.ldap.query.LdapQueryBuilder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.core.model.User;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Controller
public class DefaultLoginController extends AbstractController {

    @Value("${account.lock.time}")
    protected long accountLockTime;

    @Value("${account.lock.count}")
    protected long accountLockCount;

    @Autowired
    protected LdapTemplate ldapTemplate;

    /* User's login history using in-memory account locking */
    private static ConcurrentHashMap<String, User> userLoginHistory = new ConcurrentHashMap<>();

    @GetMapping(value = "/login")
    public ModelAndView doGet(ModelAndView mav, HttpServletRequest req, HttpServletResponse res, Locale locale) {
        setViewAndCommonObjects(mav, locale, "login");

        /* "Keep me logged in" is offered only on the primary login page (the vulnerable login
         * demos inherit this controller and call super.doGet, so the feature is confined to the
         * "/login" path). When the page is opened again without a session, restore the login from
         * the rememberMe cookie. */
        if (isPrimaryLoginPath(req)) {
            mav.addObject("rememberMeEnabled", Boolean.TRUE);
            mav.addObject("note", msg.getMessage("msg.note.rememberme", null, locale));
            if ("GET".equalsIgnoreCase(req.getMethod())) {
                if (isAuthenticated(req)) {
                    /* Already logged in: do not show the login form again, just go on to the
                     * page the user would reach after logging in. */
                    try {
                        res.sendRedirect(res.encodeRedirectURL(loggedInTarget(req)));
                    } catch (IOException e) {
                        log.error("Failed to redirect an authenticated user away from login.", e);
                    }
                    return null;
                }
                /* Not logged in and nothing to report (no earlier login failure or admin-only
                 * denial waiting to be shown): restore the login automatically from the
                 * rememberMe cookie. Skipping auto-login while a message is pending also avoids a
                 * redirect loop when a general employee is denied an admin-only page. */
                HttpSession current = req.getSession(false);
                boolean hasPendingMessage = current != null && current.getAttribute("authNMsg") != null;
                if (!hasPendingMessage && loginWithRememberMe(req, res)) {
                    return null;
                }
            }
        }

        HashMap<String, String[]> hiddenMap = new HashMap<>();
        Enumeration<?> paramNames = req.getParameterNames();
        while (paramNames.hasMoreElements()) {
            String paramName = (String) paramNames.nextElement();
            hiddenMap.put(paramName, req.getParameterValues(paramName));
        }
        mav.addObject("hiddenMap", hiddenMap);

        HttpSession session = req.getSession(true);
        String authNMsg = (String) session.getAttribute("authNMsg");
		if (authNMsg != null && !"authenticated".equals(authNMsg)) {
            mav.addObject("errmsg", authNMsg);
            session.setAttribute("authNMsg", null);
        }
        return mav;
    }

    @PostMapping(value = "/login")
    public ModelAndView doPost(ModelAndView mav, HttpServletRequest req, HttpServletResponse res, Locale locale)
            throws IOException {

        String userid = StringUtils.trim(req.getParameter("userid"));
        String password = StringUtils.trim(req.getParameter("password"));

        HttpSession session = req.getSession(true);
        if (!isAccountLocked(userid) && authUser(userid, password)) {
            /* if authentication succeeded, then reset account lock */
            resetAccountLock(userid);
            session = recreateSession(req, session);
            session.setAttribute("authNMsg", "authenticated");
            session.setAttribute("userid", userid);
            session.setAttribute("role", loginRole(userid));

            /* Mini-CTF: remember which attack login reached the admin area, so that only the
             * matching flag is revealed on the server information page. The value is granted
             * only when the login actually abused the vulnerability (see ctfFlagId); a normal
             * login - including a legitimate login through a vulnerable login page - yields
             * null. Always overwrite the value for this login so that a flag earned by an
             * earlier attack login is not carried over into a later, legitimate session. */
            String ctfFlagId = ctfFlagId(userid, password);
            if (ctfFlagId != null) {
                session.setAttribute("ctfFlagId", ctfFlagId);
            } else {
                session.removeAttribute("ctfFlagId");
            }

            /* Issue the rememberMe cookie when the user asked to stay logged in. Confined to the
             * primary login page (see doGet). */
            if (isPrimaryLoginPath(req) && req.getParameter("rememberMe") != null) {
                issueRememberMeCookie(res, userid);
            }

            String target = (String) session.getAttribute("target");
            if (target == null) {
                target = "admin".equals(session.getAttribute("role")) ? "/admins/main" : "/";
            } else {
                session.removeAttribute("target");
            }
            res.sendRedirect(res.encodeRedirectURL(target));
            return null;
        } else {
            session.setAttribute("authNMsg", msg.getMessage("msg.authentication.fail", null, locale));
        }
		/* account lock count +1 */
	    incrementLoginFailedCount(userid);
		return doGet(mav, req, res, locale);
    }

    protected HttpSession recreateSession(HttpServletRequest req, HttpSession session) {
        Map<String, Object> attributes = new HashMap<>();
        if (session != null) {
            Enumeration<String> attributeNames = session.getAttributeNames();
            while (attributeNames.hasMoreElements()) {
                String name = attributeNames.nextElement();
                attributes.put(name, session.getAttribute(name));
            }
            session.invalidate();
        }
        HttpSession newSession = req.getSession(true);
        for (Map.Entry<String, Object> entry : attributes.entrySet()) {
            newSession.setAttribute(entry.getKey(), entry.getValue());
        }
        return newSession;
    }

    protected void incrementLoginFailedCount(String userid) {
        User admin = getUser(userid);
        admin.setLoginFailedCount(admin.getLoginFailedCount() + 1);
        admin.setLastLoginFailedTime(new Date());
    }

    protected void resetAccountLock(String userid) {
        User admin = getUser(userid);
        admin.setLoginFailedCount(0);
        admin.setLastLoginFailedTime(null);
    }

    private User getUser(String userid) {
        User admin = userLoginHistory.get(userid);
        if (admin == null) {
            User newAdmin = new User();
            newAdmin.setUserId(userid);
            admin = userLoginHistory.putIfAbsent(userid, newAdmin);
            if (admin == null) {
                admin = newAdmin;
            }
        }
        return admin;
    }
    

    protected boolean isAccountLocked(String userid) {
        if (userid == null) {
            return false;
        }
        User admin = userLoginHistory.get(userid);
        return admin != null && admin.getLoginFailedCount() >= accountLockCount
                && (new Date().getTime() - admin.getLastLoginFailedTime().getTime() < accountLockTime);
    }

    /**
     * Id of the mini-CTF flag that this login reveals once the admin area is reached, or
     * {@code null} for none. Called after a successful authentication with the submitted
     * credentials. The default login reveals no flag; a vulnerable login page overrides this
     * to return its flag id only when the credentials actually exploited the vulnerability
     * (an auth bypass), not when a legitimate account logged in through that same page.
     */
    protected String ctfFlagId(String userId, String password) {
        return null;
    }

    /**
     * Role to store on the session for the authenticated user: {@code "admin"} or
     * {@code "employee"}. It is read from the user's {@code employeeType} attribute in the
     * directory. Login pages whose scenario is reaching the administrator area (the injection
     * bypass and brute-force demos) override this to always return {@code "admin"}.
     */
    protected String loginRole(String userId) {
        if (userId == null) {
            return "employee";
        }
        try {
            LdapQuery query = LdapQueryBuilder.query().where("uid").is(userId.trim());
            List<User> users = ldapTemplate.find(query, User.class);
            if (!users.isEmpty() && "admin".equalsIgnoreCase(users.get(0).getEmployeeType())) {
                return "admin";
            }
        } catch (Exception e) {
            log.error("Exception occurs: ", e);
        }
        return "employee";
    }

    protected boolean authUser(String userId, String password) {
        if (userId == null || password == null) {
            return false;
        }
        try {
            /* Perform a simple LDAP 'bind' authentication */
            LdapQuery query = LdapQueryBuilder.query().where("uid").is(userId);
            ldapTemplate.authenticate(query, password);
        } catch (EmptyResultDataAccessException | AuthenticationException e) {
            return false;
        } catch (Exception e) {
            log.error("Exception occurs: ", e);
            return false;
        }
        return true;
    }

    /* ===================== "Keep me logged in" (Remember Me) =====================
     * On a successful login with the checkbox ticked, a small token is serialized, Base64-encoded
     * and stored in the rememberMe cookie. When the login page is opened later without a session,
     * the token is read back from the cookie and the login is restored automatically. */

    private static final String REMEMBER_ME_COOKIE = "rememberMe";

    /* Secret used to sign the token so that an attacker cannot forge one for another user. */
    private static final byte[] REMEMBER_ME_SECRET = "r3m3mb3r-m3-s1gn1ng-k3y".getBytes(StandardCharsets.UTF_8);

    /* The rememberMe cookie is valid for 30 days. */
    private static final long REMEMBER_ME_DURATION_MS = 30L * 24 * 60 * 60 * 1000;

    /* The Remember Me feature belongs to the primary "/login" page only; the vulnerable login
     * demos inherit this controller and map to their own paths (e.g. "/xpathijc/login"). */
    protected boolean isPrimaryLoginPath(HttpServletRequest req) {
        return (req.getContextPath() + "/login").equals(req.getRequestURI());
    }

    protected boolean isAuthenticated(HttpServletRequest req) {
        HttpSession session = req.getSession(false);
        return session != null && "authenticated".equals(session.getAttribute("authNMsg"));
    }

    /** Where an already-authenticated user is sent instead of being shown the login form. */
    private String loggedInTarget(HttpServletRequest req) {
        HttpSession session = req.getSession(false);
        if (session == null) {
            return "/";
        }
        String target = (String) session.getAttribute("target");
        if (target != null) {
            session.removeAttribute("target");
            return target;
        }
        return "admin".equals(session.getAttribute("role")) ? "/admins/main" : "/";
    }

    protected void issueRememberMeCookie(HttpServletResponse res, String userid) {
        try {
            long expiresAt = System.currentTimeMillis() + REMEMBER_ME_DURATION_MS;
            RememberMeToken token = new RememberMeToken(userid, expiresAt, sign(userid, expiresAt));
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
                oos.writeObject(token);
            }
            Cookie cookie = new Cookie(REMEMBER_ME_COOKIE,
                    Base64.getEncoder().encodeToString(baos.toByteArray()));
            cookie.setPath("/");
            cookie.setHttpOnly(true);
            cookie.setMaxAge((int) (REMEMBER_ME_DURATION_MS / 1000));
            res.addCookie(cookie);
        } catch (Exception e) {
            log.error("Failed to issue the rememberMe cookie.", e);
        }
    }

    /**
     * Restores the login from the rememberMe cookie. Returns {@code true} when the user was logged
     * in and the response was redirected.
     */
    protected boolean loginWithRememberMe(HttpServletRequest req, HttpServletResponse res) {
        String value = null;
        Cookie[] cookies = req.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (REMEMBER_ME_COOKIE.equals(cookie.getName())) {
                    value = cookie.getValue();
                    break;
                }
            }
        }
        if (StringUtils.isBlank(value)) {
            return false;
        }
        try {
            byte[] data = Base64.getDecoder().decode(value);
            RememberMeToken token;
            try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(data))) {
                token = (RememberMeToken) ois.readObject();
            }
            /* The token is signed, so reject it unless the signature still matches (and it has not
             * expired) before trusting the user id it carries. */
            if (token.getExpiresAt() < System.currentTimeMillis() || !MessageDigest.isEqual(
                    token.getSignature(), sign(token.getUserid(), token.getExpiresAt()))) {
                return false;
            }
            HttpSession session = recreateSession(req, req.getSession(true));
            session.setAttribute("authNMsg", "authenticated");
            session.setAttribute("userid", token.getUserid());
            session.setAttribute("role", loginRole(token.getUserid()));
            String target = (String) session.getAttribute("target");
            if (target == null) {
                target = "admin".equals(session.getAttribute("role")) ? "/admins/main" : "/";
            } else {
                session.removeAttribute("target");
            }
            res.sendRedirect(res.encodeRedirectURL(target));
            return true;
        } catch (Exception e) {
            log.error("Failed to restore the login from the rememberMe cookie.", e);
            return false;
        }
    }

    private byte[] sign(String userid, long expiresAt) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(REMEMBER_ME_SECRET, "HmacSHA256"));
        return mac.doFinal((userid + "|" + expiresAt).getBytes(StandardCharsets.UTF_8));
    }
}
