package org.t246osslab.easybuggy4sb;

import java.io.File;

import org.apache.catalina.connector.Connector;
import org.springframework.boot.context.embedded.EmbeddedServletContainerFactory;
import org.springframework.boot.context.embedded.tomcat.TomcatEmbeddedServletContainerFactory;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.t246osslab.easybuggy4sb.core.filters.AuthenticationFilter;
import org.t246osslab.easybuggy4sb.core.filters.EncodingFilter;
import org.t246osslab.easybuggy4sb.core.filters.HttpsEnforcementFilter;
import org.t246osslab.easybuggy4sb.core.filters.SecurityFilter;

@Configuration
public class TomcatConfig {

    @Bean
    public EmbeddedServletContainerFactory servletContainerFactory() {
        TomcatEmbeddedServletContainerFactory tomcat = new TomcatEmbeddedServletContainerFactory();
        tomcat.addContextCustomizers(context -> context.setUseHttpOnly(false));
        configureDocumentRoot(tomcat);
        Connector connector = new Connector(TomcatEmbeddedServletContainerFactory.DEFAULT_PROTOCOL);
        connector.setScheme("http");
        connector.setPort(80);
        connector.setSecure(false);
        tomcat.addAdditionalTomcatConnectors(connector);
        return tomcat;
    }

    /*
     * Ensure the embedded container has a real, on-disk document root.
     *
     * When run exploded (e.g. "mvn spring-boot:run", as in docker compose) the directory
     * "src/main/webapp" exists and Spring Boot uses it as the document root, so getRealPath("")
     * returns a real path. In that case we must NOT override it, so the file-upload feature keeps
     * saving under <webapp>/uploadFiles exactly as before.
     *
     * When run from a packaged archive (e.g. "java -jar ROOT.war") there is no document root on
     * disk, so getRealPath("") returns null. The file-upload feature then falls back to a directory
     * that the container neither serves nor compiles JSPs from, so uploaded images 404 and uploaded
     * JSP web shells are not executed. Giving the container a real, writable document root restores
     * both behaviors through the standard servlet mechanism (static serving + Jasper JSP execution),
     * without any Spring MVC resource handler.
     */
    private void configureDocumentRoot(TomcatEmbeddedServletContainerFactory tomcat) {
        if (new File("src/main/webapp").isDirectory()) {
            // Exploded webapp present: keep Spring Boot's auto-detected document root unchanged.
            return;
        }
        File docRoot = new File(System.getProperty("java.io.tmpdir"), "easybuggy-webroot");
        docRoot.mkdirs();
        tomcat.setDocumentRoot(docRoot);
    }

    @Bean
    public FilterRegistrationBean encodingFilterRegistration() {
        FilterRegistrationBean registration = new FilterRegistrationBean();
        registration.setFilter(new EncodingFilter());
        registration.setOrder(1);
        return registration;
    }

    @Bean
    public FilterRegistrationBean authenticationFilterRegistration(AuthenticationFilter authenticationFilter) {
        FilterRegistrationBean registration = new FilterRegistrationBean();
        registration.setFilter(authenticationFilter);
        registration.setOrder(2);
        return registration;
    }

    @Bean
    public FilterRegistrationBean httpsEnforcementFilterRegistration(HttpsEnforcementFilter httpsEnforcementFilter) {
        FilterRegistrationBean registration = new FilterRegistrationBean();
        registration.setFilter(httpsEnforcementFilter);
        registration.setOrder(3);
        return registration;
    }

    @Bean
    public FilterRegistrationBean securityFilterRegistration(SecurityFilter securityFilter) {
        FilterRegistrationBean registration = new FilterRegistrationBean();
        registration.setFilter(securityFilter);
        registration.setOrder(4);
        return registration;
    }
}