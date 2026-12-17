package org.t246osslab.easybuggy4sb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Behaviour test for the email validation feature ({@code /emailvalidation}),
 * which uses a ReDoS-prone regular expression.
 *
 * <p>These tests exercise only the ordinary, fast outcomes (a normal address is
 * accepted, a clearly malformed one is rejected). The catastrophic-backtracking
 * input that triggers the ReDoS is <em>deliberately not</em> sent here: Java's
 * regex matching is not interruptible, so it would hang the test JVM and hold a
 * CPU core for the rest of the run. The denial-of-service effect is verified
 * manually against a running server instead.
 */
public class EmailValidationTest extends AbstractWebTest {

    // Requests go out with the Japanese locale (see AbstractWebTest), so the
    // messages resolve to Japanese: "有効な形式" (valid) / "無効な形式" (invalid).

    @Test
    public void ordinaryAddressIsAccepted() throws Exception {
        assertThat(validate("foo@example.com")).contains("有効な形式");
    }

    @Test
    public void malformedAddressIsRejected() throws Exception {
        // "foo@" is clearly invalid and short, so it fails fast with no backtracking.
        assertThat(validate("foo@")).contains("無効な形式");
    }

    private String validate(String email) throws Exception {
        MvcResult result = mockMvc.perform(httpsGet("/emailvalidation").param("email", email))
                .andExpect(status().isOk())
                .andReturn();
        return String.valueOf(result.getModelAndView().getModel().get("msg"));
    }
}
