package org.t246osslab.easybuggy4sb.vulnerabilities;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.controller.DefaultLoginController;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Login that authenticates against a legacy {@code tomcat-users.xml} file, kept
 * so that accounts from the previous application can still log in to this one
 * for backward compatibility. The XPath expression is built by concatenating
 * the submitted user ID and password, so it is vulnerable to XPath injection.
 */
@Controller
public class XPathInjectionController extends DefaultLoginController {

    @Override
    @GetMapping(value = "/xpathijc/login")
    public ModelAndView doGet(ModelAndView mav, HttpServletRequest req, HttpServletResponse res, Locale locale) {
        req.setAttribute("note", msg.getMessage("msg.note.xpath.injection", null, locale));
        super.doGet(mav, req, res, locale);
        return mav;
    }

    @Override
    @PostMapping(value = "/xpathijc/login")
    public ModelAndView doPost(ModelAndView mav, HttpServletRequest req, HttpServletResponse res, Locale locale) throws IOException {
        return super.doPost(mav, req, res, locale);
    }

    @Override
    protected String loginRole(String userId) {
        /* This is a (legacy) administrator login page, so a successful login - whether a genuine
         * account or an injection bypass - reaches the administrator area. */
        return "admin";
    }

    @Override
    protected String ctfFlagId(String userId, String password) {
        /* Grant the flag only when the login succeeded by injection, i.e. the credentials are
         * not a legitimate exact username/password pair in tomcat-users.xml. A genuine account
         * logging in through this legacy page therefore reveals no flag. */
        return isLegitimateLogin(userId, password) ? null : "xpath_injection";
    }

    @Override
    protected boolean authUser(String userId, String password) {

        if (StringUtils.isBlank(userId) || StringUtils.isBlank(password)) {
            return false;
        }
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            Document doc;
            try (InputStream is = getClass().getResourceAsStream("/xml/tomcat-users.xml")) {
                doc = dbf.newDocumentBuilder().parse(is);
            }
            XPath xpath = XPathFactory.newInstance().newXPath();
            String expression = "/tomcat-users/user[@username='" + userId.trim()
                    + "' and @password='" + password.trim() + "']";
            NodeList nodes = (NodeList) xpath.evaluate(expression, doc, XPathConstants.NODESET);
            if (nodes.getLength() == 0) {
                return false;
            }
        } catch (Exception e) {
            log.error("Exception occurs: ", e);
            return false;
        }
        return true;
    }

    /**
     * Whether the credentials are a genuine username/password pair in tomcat-users.xml, compared
     * as plain strings (no XPath), so an injection payload cannot make this return true.
     */
    private boolean isLegitimateLogin(String userId, String password) {
        if (StringUtils.isBlank(userId) || StringUtils.isBlank(password)) {
            return false;
        }
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            Document doc;
            try (InputStream is = getClass().getResourceAsStream("/xml/tomcat-users.xml")) {
                doc = dbf.newDocumentBuilder().parse(is);
            }
            NodeList users = doc.getElementsByTagName("user");
            for (int i = 0; i < users.getLength(); i++) {
                Element user = (Element) users.item(i);
                if (userId.trim().equals(user.getAttribute("username"))
                        && password.trim().equals(user.getAttribute("password"))) {
                    return true;
                }
            }
        } catch (Exception e) {
            log.error("Exception occurs: ", e);
        }
        return false;
    }
}
