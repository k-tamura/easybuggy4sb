package org.t246osslab.easybuggy4sb;

import java.io.OutputStream;
import java.io.PrintStream;

import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;
import javax.servlet.annotation.WebListener;

import org.owasp.esapi.ESAPI;

@WebListener
public class InitializationListener implements ServletContextListener {
    public void contextInitialized(ServletContextEvent event) {

        /*
         * Reproduce the behaviour of Apache Commons Collections 3.2.1 and earlier, where the
         * functor classes (InvokerTransformer and friends) could be deserialized without any
         * restriction. Version 3.2.2 blocks this by default; re-enabling it here makes the classic
         * deserialization gadget chains work again, so the insecure deserialization demo (the
         * login page's rememberMe cookie) can actually be exploited.
         */
        System.setProperty("org.apache.commons.collections.enableUnsafeSerialization", "true");

        /*
         * Suppress noisy messages output by the ESAPI library. For more detail:
         * https://stackoverflow.com/questions/45857064/how-to-suppress-messages-output-by-esapi-library
         */
        PrintStream original = System.out;
        try (PrintStream out = new PrintStream(new OutputStream() {
            @Override
            public void write(int b) {
                // Do nothing
            }
        })) {
            System.setOut(out);
            System.setErr(out);
            ESAPI.encoder();
        } catch (Exception e) {
            // Do nothing
        } finally {
            System.setOut(original);
        }
    }

    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        // Do nothing
    }
}
