package org.t246osslab.easybuggy4sb.vulnerabilities;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.controller.DefaultLoginController;
import org.t246osslab.easybuggy4sb.controller.RememberMeToken;

/**
 * Login page with a "Keep me logged in" (Remember Me) feature. On a successful login with the
 * checkbox ticked, a small token is serialized, Base64-encoded and stored in the rememberMe cookie.
 * When this login page is opened later without a session, the token is read back from the cookie
 * and the login is restored automatically.
 */
@Controller
public class InsecureDeserializationController extends DefaultLoginController {

    private static final String REMEMBER_ME_COOKIE = "rememberMe";

    /* Secret used to sign the token so that an attacker cannot forge one for another user. */
    private static final byte[] REMEMBER_ME_SECRET = "r3m3mb3r-m3-s1gn1ng-k3y".getBytes(StandardCharsets.UTF_8);

    /* The rememberMe cookie is valid for 30 days. */
    private static final long REMEMBER_ME_DURATION_MS = 30L * 24 * 60 * 60 * 1000;

    @Override
    @GetMapping(value = "/deserialization/login")
    public ModelAndView doGet(ModelAndView mav, HttpServletRequest req, HttpServletResponse res, Locale locale) {
        mav.addObject("rememberMeEnabled", Boolean.TRUE);
        mav.addObject("note", msg.getMessage("msg.note.rememberme", null, locale));

        /* doPost calls doGet to show the form again after a failed login: only a real GET request
         * tries to skip the form or to restore the login. */
        if ("GET".equalsIgnoreCase(req.getMethod())) {
            if (isAuthenticated(req)) {
                /* Already logged in: do not show the login form again, just go on to the page the
                 * user would reach after logging in. */
                try {
                    res.sendRedirect(res.encodeRedirectURL(loggedInTarget(req)));
                } catch (IOException e) {
                    log.error("Failed to redirect an authenticated user away from login.", e);
                }
                return null;
            }
            /* Not logged in and nothing to report (no earlier login failure waiting to be shown):
             * restore the login automatically from the rememberMe cookie. */
            HttpSession current = req.getSession(false);
            boolean hasPendingMessage = current != null && current.getAttribute("authNMsg") != null;
            if (!hasPendingMessage && loginWithRememberMe(req, res)) {
                return null;
            }
        }
        super.doGet(mav, req, res, locale);
        return mav;
    }

    @Override
    @PostMapping(value = "/deserialization/login")
    public ModelAndView doPost(ModelAndView mav, HttpServletRequest req, HttpServletResponse res, Locale locale)
            throws IOException {
        return super.doPost(mav, req, res, locale);
    }

    /** Issues the rememberMe cookie when the user asked to stay logged in. */
    @Override
    protected void onLoginSucceeded(HttpServletRequest req, HttpServletResponse res, String userid) {
        if (req.getParameter("rememberMe") != null) {
            issueRememberMeCookie(res, userid);
        }
    }

    private boolean isAuthenticated(HttpServletRequest req) {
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

    private void issueRememberMeCookie(HttpServletResponse res, String userid) {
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
            cookie.setMaxAge((int) (REMEMBER_ME_DURATION_MS / 1000));
            /* Match the cookie policy of the rest of the login flow: the session cookie (JSESSIONID)
             * is Secure but, because the app sets useHttpOnly(false), is neither HttpOnly nor
             * SameSite. The rememberMe cookie follows suit - Secure, and persistent for 30 days. */
            cookie.setSecure(true);
            res.addCookie(cookie);
        } catch (Exception e) {
            log.error("Failed to issue the rememberMe cookie.", e);
        }
    }

    /**
     * Restores the login from the rememberMe cookie. Returns {@code true} when the user was logged
     * in and the response was redirected.
     */
    private boolean loginWithRememberMe(HttpServletRequest req, HttpServletResponse res) {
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
