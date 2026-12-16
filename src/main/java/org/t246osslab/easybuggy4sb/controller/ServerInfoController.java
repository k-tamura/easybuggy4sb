package org.t246osslab.easybuggy4sb.controller;

import java.util.Locale;
import java.util.Properties;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.core.flag.FlagService;

@Controller
public class ServerInfoController extends AbstractController {

    @Autowired
    private FlagService flagService;

    @RequestMapping(value = "/serverinfo")
    public ModelAndView serverinfo(ModelAndView mav, HttpServletRequest req, Locale locale) {
        setViewAndCommonObjects(mav, locale, "serverinfo");
        Properties properties = new Properties();
        properties.putAll(System.getProperties());
        /* Mini-CTF: expose only the flag of the attack that actually reached the admin area.
         * The login type that authenticated the session is recorded on the session (see
         * DefaultLoginController#ctfFlagId), so an LDAP-injection login reveals only the LDAP
         * flag and an XPath-injection login only the XPath flag; a normal login reveals none.
         * The flags are not stored in the database, so the pivoting webshell that dumps every
         * table does not reveal them. */
        HttpSession session = req.getSession(false);
        String ctfFlagId = (session == null) ? null : (String) session.getAttribute("ctfFlagId");
        if ("ldap_injection".equals(ctfFlagId)) {
            String flag = flagService.value("ldap_injection");
            if (flag != null) {
                properties.setProperty("easybuggy.admin.ldap.secret", flag);
            }
        } else if ("xpath_injection".equals(ctfFlagId)) {
            String flag = flagService.value("xpath_injection");
            if (flag != null) {
                properties.setProperty("easybuggy.admin.xpath.secret", flag);
            }
        }
        mav.addObject("properties", properties);
        return mav;
    }
}
