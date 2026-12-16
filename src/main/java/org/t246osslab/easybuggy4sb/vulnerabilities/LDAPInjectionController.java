package org.t246osslab.easybuggy4sb.vulnerabilities;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.ldap.query.LdapQuery;
import org.springframework.ldap.query.LdapQueryBuilder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.controller.DefaultLoginController;
import org.t246osslab.easybuggy4sb.core.model.User;

@Controller
public class LDAPInjectionController extends DefaultLoginController {

    @Override
    @GetMapping(value = "/ldapijc/login")
    public ModelAndView doGet(ModelAndView mav, HttpServletRequest req, HttpServletResponse res, Locale locale) {
        req.setAttribute("note", msg.getMessage("msg.note.ldap.injection", null, locale));
        super.doGet(mav, req, res, locale);
        return mav;
    }

    @Override
    @PostMapping(value = "/ldapijc/login")
    public ModelAndView doPost(ModelAndView mav, HttpServletRequest req, HttpServletResponse res, Locale locale) throws IOException {
        return super.doPost(mav, req, res, locale);
    }

	@Override
	protected String loginRole(String userId) {
		/* This is an administrator login page, so a successful login - whether a genuine account
		 * or an injection bypass - reaches the administrator area. */
		return "admin";
	}

	@Override
	protected String ctfFlagId(String userId, String password) {
		/* Grant the flag only when the login succeeded by injection, i.e. an escaped
		 * (injection-safe) filter would not have authenticated these credentials. A genuine
		 * account logging in through this page therefore reveals no flag. */
		return isLegitimateLogin(userId, password) ? null : "ldap_injection";
	}

	/**
	 * Whether the credentials authenticate through an escaped filter, in which LDAP
	 * metacharacters in the input are neutralised, so an injection payload cannot make this
	 * return true while a genuine credential pair still does.
	 */
	private boolean isLegitimateLogin(String userId, String password) {
		if (StringUtils.isBlank(userId) || StringUtils.isBlank(password)) {
			return false;
		}
		try {
			LdapQuery query = LdapQueryBuilder.query()
					.filter("(&(uid=" + encodeForLDAP(userId.trim()) + ")(userPassword="
							+ encodeForLDAP(password.trim()) + "))");
			return !ldapTemplate.find(query, User.class).isEmpty();
		} catch (Exception e) {
			return false;
		}
	}

	@Override
	protected boolean authUser(String userId, String password) {

		if (StringUtils.isBlank(userId) || userId.length() < 5 || StringUtils.isBlank(password)
				|| password.length() < 8) {
			return false;
		}
		try {
			LdapQuery query = LdapQueryBuilder.query()
					.filter("(&(uid=" + userId.trim() + ")(userPassword=" + password.trim() + "))");
			List<User> users = ldapTemplate.find(query, User.class);
			if (users.isEmpty()) {
				return false;
			}
		} catch (EmptyResultDataAccessException e) {
			return false;
		} catch (Exception e) {
			log.error("Exception occurs: ", e);
			return false;
		}
		return true;
	}
}
