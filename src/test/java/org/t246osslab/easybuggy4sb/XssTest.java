package org.t246osslab.easybuggy4sb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Behaviour test for the reflected cross-site scripting feature ({@code /xss}).
 * In-process rendering only (no external service).
 *
 * <p><strong>Note:</strong> this is a deliberately vulnerable teaching
 * application, so this test asserts that the <em>insecure</em> behaviour still
 * works. If a future change accidentally adds output encoding, the demo loses
 * its point and this test fails on purpose to flag that.
 */
public class XssTest extends AbstractWebTest {

    @Test
    public void reflectedInputIsNotHtmlEscaped() throws Exception {
        // The page echoes the reversed input without output encoding. Sending
        // "<xyz>" is reflected (reversed) as the raw sequence ">zyx<"; the raw
        // angle brackets prove there is no escaping, which is the XSS flaw.
        MvcResult result = mockMvc.perform(httpsGet("/xss").param("string", "<xyz>"))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains(">zyx<");
        assertThat(body).doesNotContain("&gt;zyx&lt;");
    }
}
