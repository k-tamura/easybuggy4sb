package org.t246osslab.easybuggy4sb.core.filters;

import java.io.IOException;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.apache.tomcat.util.http.fileupload.FileUploadException;
import org.apache.tomcat.util.http.fileupload.disk.DiskFileItemFactory;
import org.apache.tomcat.util.http.fileupload.servlet.ServletFileUpload;
import org.apache.tomcat.util.http.fileupload.servlet.ServletRequestContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UrlPathHelper;

/**
 * Servlet Filter for security
 */
@Component
public class SecurityFilter implements Filter {

    @Autowired
    private MessageSource msg;
    
    /**
     * The maximum size permitted for the complete request.
     */
    private static final int REQUEST_SIZE_MAX = 1024 * 1024 * 50;

    /**
     * The maximum size permitted for a single uploaded file.
     */
    private static final int FILE_SIZE_MAX = 1024 * 1024 * 10;

    private static final UrlPathHelper URL_PATH_HELPER = new UrlPathHelper();

    /**
     * Prevent several security vulnerabilities.
     * 
     * @see Filter#doFilter(ServletRequest, ServletResponse, FilterChain)
     */
    @Override
    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) req;
        HttpServletResponse response = (HttpServletResponse) res;
        String target = request.getRequestURI();
        
         /* Prevent clickjacking if target is not /admins/clickjacking ... */
        if (!target.startsWith("/admins/clickjacking")) {
            response.addHeader("Content-Security-Policy", "frame-ancestors 'self'");
        }
        /* Prevent Content-Type sniffing */
        response.addHeader("X-Content-Type-Options", "nosniff");

        /* Prevent XSS */
        response.addHeader("X-XSS-Protection", "1; mode=block");

        /*
         * Make the browser's Back/Forward behavior predictable. Without an explicit Cache-Control header,
         * whether a page is restored from the cache or requested again is left to each browser's heuristics.
         * The header is set before the chain, so a controller or Spring's resource handler can still override it.
         */
        response.setHeader("Cache-Control", isAuthenticationRelated(request) ? "no-store" : "no-cache, private");

        /* Prevent uploading large files if target starts with /ureupload, /xee, or /xxe */
        if ((target.startsWith("/ureupload") || target.startsWith("/xee") || target.startsWith("/xxe"))
                && request.getMethod().equalsIgnoreCase("POST")) {
            ServletFileUpload upload = new ServletFileUpload();
            upload.setFileItemFactory(new DiskFileItemFactory());
            upload.setFileSizeMax(FILE_SIZE_MAX); // 10MB
            upload.setSizeMax(REQUEST_SIZE_MAX); // 50MB
            try {
                upload.parseRequest(new ServletRequestContext(request));
            } catch (FileUploadException e) {
                req.setAttribute("errorMessage", msg.getMessage("msg.max.file.size.exceed", null, request.getLocale()));
            }
        }

       chain.doFilter(req, res);
    }

    /**
     * Pages whose content depends on the login state must not be kept by the browser; otherwise, going back
     * after logging out shows the page of the logged-in user, for example.
     */
    private static boolean isAuthenticationRelated(HttpServletRequest request) {
        // The path without path parameters such as ";jsessionid=..." (added to the URL of the session fixation page)
        String target = URL_PATH_HELPER.getPathWithinApplication(request);
        if (target.startsWith("/admins") || "/serverinfo".equals(target) || target.endsWith("/login")
                || "/logout".equals(target) || "/oidclogout".equals(target) || "/vulnerableoidcrp".equals(target)
                || "/start".equals(target) || "/callback".equals(target)) {
            return true;
        }
        HttpSession session = request.getSession(false);
        return session != null
                && (session.getAttribute("userid") != null || session.getAttribute("username") != null);
    }

    @Override
    public void destroy() {
        // Do nothing
    }

    @Override
    public void init(FilterConfig arg0) {
        // Do nothing
    }
}
