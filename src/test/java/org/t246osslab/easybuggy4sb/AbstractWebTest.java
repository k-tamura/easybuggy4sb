package org.t246osslab.easybuggy4sb;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Locale;

import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Base class for the web (MockMvc) tests.
 *
 * <p>All test classes share the <em>same</em> context configuration
 * ({@code @SpringBootTest} + {@code @AutoConfigureMockMvc}) on purpose: the
 * embedded LDAP server binds a fixed port (8389, see
 * {@code application.properties}), so if different test classes used different
 * configurations the Spring TestContext framework would keep several contexts
 * open at once and the second embedded LDAP server would fail to bind. Keeping
 * one configuration means one cached context and one LDAP bind for the whole
 * run.
 *
 * <p>The default {@code webEnvironment} is {@code MOCK}, so no real servlet
 * container (and therefore no port 80/443 or TLS keystore) is needed; the
 * application's servlet filters and interceptors are still applied by MockMvc.
 */
@RunWith(SpringRunner.class)
@SpringBootTest
@AutoConfigureMockMvc
public abstract class AbstractWebTest {

    @Autowired
    protected MockMvc mockMvc;

    /**
     * A GET request marked as secure and with the Japanese locale, so that the
     * {@code HttpsEnforcementFilter} lets it through (it redirects plain HTTP to
     * HTTPS) and messages resolve to Japanese.
     */
    protected MockHttpServletRequestBuilder httpsGet(String url) {
        return get(url).secure(true).locale(Locale.JAPANESE);
    }

    /** A POST counterpart of {@link #httpsGet(String)}. */
    protected MockHttpServletRequestBuilder httpsPost(String url) {
        return post(url).secure(true).locale(Locale.JAPANESE);
    }

    /**
     * Logs in through {@code /login} with the given credentials and returns the
     * authenticated session (the controller recreates the session on success,
     * so this is the new one). Caller passes the returned session on later
     * requests with {@code .session(...)}.
     */
    protected MockHttpSession login(String userid, String password) throws Exception {
        MvcResult result = mockMvc.perform(httpsPost("/login")
                .param("userid", userid)
                .param("password", password))
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
