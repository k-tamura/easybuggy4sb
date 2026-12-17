package org.t246osslab.easybuggy4sb.vulnerabilities;

import java.util.Locale;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.controller.AbstractController;

/**
 * Checks whether a submitted string is a valid email address. The pattern looks
 * like an ordinary email validation regular expression and accepts and rejects
 * normal addresses correctly, but for some inputs the match takes a very long
 * time, so the page is vulnerable to ReDoS (Regular Expression Denial of
 * Service).
 */
@Controller
public class EmailValidationController extends AbstractController {

    /**
     * A commonly copied "validate an email address" regular expression. It works
     * for ordinary input, so the problem is not obvious from reading it.
     */
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^([a-zA-Z0-9])(([\\-.]|[_]+)?([a-zA-Z0-9]+))*(@){1}[a-z0-9]+[.]{1}"
                    + "(([a-z]{2,3})|([a-z]{2,3}[.]{1}[a-z]{2,3}))$");

    @RequestMapping(value = "/emailvalidation")
    public ModelAndView process(@RequestParam(value = "email", required = false) String email,
            ModelAndView mav, Locale locale) {
        setViewAndCommonObjects(mav, locale, "emailvalidation");
        mav.addObject("note", msg.getMessage("msg.note.emailvalidation", null, locale));
        if (StringUtils.isNotBlank(email)) {
            mav.addObject("email", email);
            boolean valid = EMAIL_PATTERN.matcher(email).matches();
            mav.addObject("msg", msg.getMessage(valid ? "msg.email.valid" : "msg.email.invalid",
                    null, locale));
        }
        return mav;
    }
}
