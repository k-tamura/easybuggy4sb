package org.t246osslab.easybuggy4sb.controller;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
public class DefaultLogoutController {

	@RequestMapping(value = "/logout")
	public String process(HttpSession ses, HttpServletResponse res) {

        ses.invalidate();

        /* Clear the "Keep me logged in" cookie as well, otherwise the next visit to the login page
         * would restore the login from it and the user would appear logged in again. */
        Cookie rememberMe = new Cookie("rememberMe", "");
        rememberMe.setPath("/");
        rememberMe.setMaxAge(0);
        res.addCookie(rememberMe);

        return "redirect:/";
    }
}
