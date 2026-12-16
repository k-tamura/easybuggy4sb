package org.t246osslab.easybuggy4sb.vulnerabilities;

import java.io.Serializable;
import java.util.Locale;

import javax.naming.Name;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.ldap.core.DirContextAdapter;
import org.springframework.ldap.core.LdapTemplate;
import org.springframework.ldap.query.LdapQuery;
import org.springframework.ldap.query.LdapQueryBuilder;
import org.springframework.ldap.support.LdapNameBuilder;
import org.springframework.stereotype.Controller;
import org.t246osslab.easybuggy4sb.core.model.User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.controller.AbstractController;

/**
 * A user registration (sign-up) page. The submitted request parameters are bound onto the
 * {@link Account} object as a whole, so every field of the object - including the privileged
 * {@code admin} field that the sign-up form does not expose - can be set from the request.
 * The page is therefore vulnerable to mass assignment (a.k.a. over-posting / autobinding):
 * an attacker can register an administrator account and then log in as an administrator.
 *
 * <p>The registered account is stored in the directory (LDAP) with the email address as the
 * user ID, so it can then be used on the ordinary login page. A normal sign-up creates a general
 * employee; over-posting {@code admin=true} creates an administrator who can reach the
 * administrator-only pages.
 */
@Controller
public class MassAssignmentController extends AbstractController {

    @Autowired
    private LdapTemplate ldapTemplate;

    @GetMapping(value = "/massassignment")
    public ModelAndView doGet(ModelAndView mav, Locale locale) {
        setViewAndCommonObjects(mav, locale, "massassignment");
        if (!mav.getModel().containsKey("account")) {
            mav.addObject("account", new Account());
        }
        return mav;
    }

    @PostMapping(value = "/massassignment")
    public ModelAndView doPost(ModelAndView mav, @ModelAttribute("account") Account account, Locale locale) {
        setViewAndCommonObjects(mav, locale, "massassignment");

        if (StringUtils.isBlank(account.getUserid()) || StringUtils.isBlank(account.getEmail())
                || StringUtils.isBlank(account.getPassword())) {
            mav.addObject("errmsg", msg.getMessage("msg.registration.input.required", null, locale));
            return mav;
        }

        if (accountExists(account.getUserid().trim())) {
            mav.addObject("errmsg", msg.getMessage("msg.registration.duplicate", null, locale));
            return mav;
        }

        try {
            registerAccount(account);
        } catch (Exception e) {
            log.error("Exception occurs: ", e);
            mav.addObject("errmsg", msg.getMessage("msg.unknown.exception.occur", null, locale));
            mav.addObject("detailmsg", e.getMessage());
            return mav;
        }

        mav.addObject("registered", Boolean.TRUE);
        if (account.isAdmin()) {
            mav.addObject("escalated", Boolean.TRUE);
        }
        return mav;
    }

    /**
     * Store the account in the directory with the entered user name as its uid (login ID). The
     * whole {@link Account} is persisted, so the over-posted {@code admin} flag is written out as
     * the {@code employeeType} role, which is exactly the mass assignment flaw being demonstrated.
     */
    private void registerAccount(Account account) {
        String uid = account.getUserid().trim();
        Name dn = LdapNameBuilder.newInstance()
                .add("dc", "org").add("dc", "t246osslab").add("ou", "people").add("uid", uid).build();
        DirContextAdapter ctx = new DirContextAdapter(dn);
        ctx.setAttributeValues("objectclass",
                new String[] { "top", "person", "organizationalPerson", "inetOrgPerson" });
        String lastName = StringUtils.trimToNull(account.getLastName());
        String firstName = StringUtils.trimToNull(account.getFirstName());
        /* cn and sn are mandatory for the person object class, so fall back to the user ID when
         * the (optional) last/first name are not entered. */
        String fullName = StringUtils.trimToNull(
                StringUtils.join(new String[] { lastName, firstName }, ' ').trim());
        ctx.setAttributeValue("uid", uid);
        ctx.setAttributeValue("cn", fullName != null ? fullName : uid);
        ctx.setAttributeValue("sn", lastName != null ? lastName : uid);
        if (firstName != null) {
            ctx.setAttributeValue("givenName", firstName);
        }
        ctx.setAttributeValue("mail", account.getEmail().trim());
        ctx.setAttributeValue("userPassword", account.getPassword().trim());
        ctx.setAttributeValue("employeeType", account.isAdmin() ? "admin" : "employee");
        ldapTemplate.bind(ctx);
    }

    /** Whether an account with this user ID (uid) already exists in the directory. */
    private boolean accountExists(String uid) {
        try {
            LdapQuery query = LdapQueryBuilder.query().where("uid").is(uid);
            return !ldapTemplate.find(query, User.class).isEmpty();
        } catch (Exception e) {
            log.error("Exception occurs: ", e);
            return false;
        }
    }

    public static class Account implements Serializable {

        private static final long serialVersionUID = 1L;

        private String userid;
        private String lastName;
        private String firstName;
        private String email;
        private String password;
        private boolean admin;

        public String getUserid() {
            return userid;
        }

        public void setUserid(String userid) {
            this.userid = userid;
        }

        public String getLastName() {
            return lastName;
        }

        public void setLastName(String lastName) {
            this.lastName = lastName;
        }

        public String getFirstName() {
            return firstName;
        }

        public void setFirstName(String firstName) {
            this.firstName = firstName;
        }

        public String getEmail() {
            return email;
        }

        public void setEmail(String email) {
            this.email = email;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public boolean isAdmin() {
            return admin;
        }

        public void setAdmin(boolean admin) {
            this.admin = admin;
        }
    }
}
