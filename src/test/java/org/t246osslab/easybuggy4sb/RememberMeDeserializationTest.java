package org.t246osslab.easybuggy4sb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.util.Base64;

import javax.servlet.http.Cookie;

import org.junit.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.t246osslab.easybuggy4sb.controller.RememberMeToken;

/**
 * Behaviour test for the login page's "Keep me logged in" (Remember Me) feature, which is
 * vulnerable to insecure deserialization.
 *
 * <p>These tests cover the ordinary round trip (logging in with the checkbox ticked issues a
 * {@code rememberMe} cookie, and opening the login page with that cookie restores the login) and
 * the defensive observations that a forged or unrecognisable cookie does not log anybody in. The
 * actual exploit (a crafted serialized gadget in the cookie that runs an OS command) is
 * <em>not</em> reproduced here: it depends on the ysoserial gadget chain and would execute a
 * command on the host, so it is demonstrated manually against a running server instead.
 */
public class RememberMeDeserializationTest extends AbstractWebTest {

    @Test
    public void loginWithRememberMeIssuesCookieThatRestoresTheLogin() throws Exception {
        MvcResult post = mockMvc.perform(httpsPost("/login")
                .param("userid", "admin")
                .param("password", "password")
                .param("rememberMe", "true"))
                .andReturn();
        Cookie cookie = post.getResponse().getCookie("rememberMe");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isNotEmpty();

        // Opening the login page again with the cookie restores the login (admin -> /admins/main).
        mockMvc.perform(httpsGet("/login").cookie(cookie))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admins/main"));
    }

    @Test
    public void loginWithoutRememberMeIssuesNoCookie() throws Exception {
        MvcResult post = mockMvc.perform(httpsPost("/login")
                .param("userid", "admin")
                .param("password", "password"))
                .andReturn();
        assertThat(post.getResponse().getCookie("rememberMe")).isNull();
    }

    @Test
    public void forgedTokenWithWrongSignatureIsRejected() throws Exception {
        // A well-formed RememberMeToken but with a signature that was not produced by the server's
        // secret: deserialization succeeds, but the signature check that runs afterwards rejects it,
        // so no login happens and the login page renders normally.
        long expiresAt = System.currentTimeMillis() + 60_000;
        Cookie cookie = new Cookie("rememberMe", serialize(new RememberMeToken("admin", expiresAt,
                new byte[] { 1, 2, 3, 4 })));
        mockMvc.perform(httpsGet("/login").cookie(cookie))
                .andExpect(status().isOk());
    }

    @Test
    public void unrecognisedCookieStillRendersLogin() throws Exception {
        Cookie cookie = new Cookie("rememberMe", "bm90LXNlcmlhbGl6ZWQtZGF0YQ==");
        mockMvc.perform(httpsGet("/login").cookie(cookie))
                .andExpect(status().isOk());
    }

    @Test
    public void rememberMeCheckboxIsShownOnLoginPage() throws Exception {
        MvcResult result = mockMvc.perform(httpsGet("/login"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("name=\"rememberMe\"");
    }

    private String serialize(RememberMeToken token) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(token);
        }
        return Base64.getEncoder().encodeToString(baos.toByteArray());
    }
}
