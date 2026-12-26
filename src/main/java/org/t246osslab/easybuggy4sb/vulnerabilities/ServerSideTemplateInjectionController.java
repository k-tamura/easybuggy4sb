package org.t246osslab.easybuggy4sb.vulnerabilities;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.t246osslab.easybuggy4sb.controller.AbstractController;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.TemplateProcessingParameters;
import org.thymeleaf.context.Context;
import org.thymeleaf.resourceresolver.IResourceResolver;
import org.thymeleaf.templateresolver.TemplateResolver;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Server-Side Template Injection (SSTI).
 *
 * <p>Realistic scenario: the product sends transactional e-mails that are rendered with the
 * Thymeleaf template engine, and this screen lets a user edit the e-mail body template and see a
 * live preview filled in with sample values ({@code name}, {@code company}, {@code today}). The
 * preview feeds the user-supplied string straight into a Thymeleaf {@link TemplateEngine}, so the
 * whole string is treated as a template rather than as data.</p>
 *
 * <p>Because template expressions in the string are evaluated on the server, an attacker can write
 * expressions that reach arbitrary Java &mdash; for example {@code ${7*7}} (which renders as
 * {@code 49}), reading a system property, or spawning an OS command &mdash; instead of only
 * substituting the intended variables.</p>
 */
@Controller
public class ServerSideTemplateInjectionController extends AbstractController {

    /** Default, harmless sample the form is pre-filled with. */
    private static final String SAMPLE_TEMPLATE =
            "<div>\n"
            + "  <p>Dear <span th:text=\"${name}\">name</span>,</p>\n"
            + "  <p>Thank you for registering with <span th:text=\"${company}\">company</span>.</p>\n"
            + "  <p>Issued on <span th:text=\"${today}\">date</span>.</p>\n"
            + "</div>";

    /** A Thymeleaf engine that treats the string passed to {@code process(...)} as the template itself. */
    private final TemplateEngine templateEngine;

    public ServerSideTemplateInjectionController() {
        TemplateResolver resolver = new TemplateResolver();
        resolver.setResourceResolver(new IResourceResolver() {
            @Override
            public String getName() {
                return "ssti-string-resolver";
            }

            @Override
            public InputStream getResourceAsStream(TemplateProcessingParameters params, String resourceName) {
                // The "template name" handed to process(...) is itself the template content.
                return new ByteArrayInputStream(resourceName.getBytes(StandardCharsets.UTF_8));
            }
        });
        resolver.setTemplateMode("XHTML");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setCacheable(false);
        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
        this.templateEngine = engine;
    }

    @RequestMapping(value = "/ssti")
    public ModelAndView process(@RequestParam(value = "template", required = false) String template,
                                ModelAndView mav, Locale locale) {
        setViewAndCommonObjects(mav, locale, "serversidetemplateinjection");

        String templateToUse = StringUtils.isBlank(template) ? SAMPLE_TEMPLATE : template;
        mav.addObject("template", templateToUse);

        Context ctx = new Context(locale);
        ctx.setVariable("name", "Joe");
        ctx.setVariable("company", "EasyBuggy Inc.");
        ctx.setVariable("today", LocalDate.now().format(DateTimeFormatter.ISO_DATE));

        try {
            String rendered = templateEngine.process(templateToUse, ctx);
            mav.addObject("rendered", rendered);
        } catch (Exception e) {
            mav.addObject("errmsg", msg.getMessage("msg.ssti.render.error", null, locale));
            mav.addObject("detailmsg", e.getMessage());
            log.debug("SSTI rendering failed: ", e);
        }
        return mav;
    }
}
