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

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;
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

            onLoginSucceeded(req, res, userid);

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

    /**
     * Called after a successful login, before the user is redirected to the target page. A login
     * page that needs to add something to the response (for example, a cookie) overrides this.
     * The default login does nothing.
     */
    protected void onLoginSucceeded(HttpServletRequest req, HttpServletResponse res, String userid) {
        // Do nothing
    }
}
