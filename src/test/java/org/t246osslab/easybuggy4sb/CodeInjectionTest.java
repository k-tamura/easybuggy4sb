package org.t246osslab.easybuggy4sb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Behaviour test for the code injection feature ({@code /codeijc}). The input is
 * meant to be parsed as JSON via {@code JSON.parse('<input>')} on the embedded
 * JavaScript engine, but the controller never escapes single quotes, so the
 * input can break out of the string literal and run arbitrary script. In-process
 * only (no external service).
 *
 * <p><strong>Note:</strong> this is a deliberately vulnerable teaching
 * application, so these tests assert that the <em>insecure</em> behaviour still
 * works. If a future change escapes the quotes (or parses JSON safely), the demo
 * loses its point and these tests fail on purpose to flag that.
 */
public class CodeInjectionTest extends AbstractWebTest {

    @Test
    public void validJsonIsReportedValid() throws Exception {
        Map<String, Object> model = submit("{\"a\":1}");
        assertThat(model.get("msg")).isNotNull();      // "valid JSON" message
        assertThat(model.get("detailmsg")).isNull();   // no script error
    }

    @Test
    public void injectedScriptIsExecuted() throws Exception {
        // The eval string becomes: JSON.parse('1'); throw 'CODEINJECTIONPROOF'; ('1')
        // so the injected throw runs, proving the input was executed as code and
        // not merely parsed as data. The thrown marker surfaces in detailmsg.
        Map<String, Object> model = submit("1'); throw 'CODEINJECTIONPROOF'; ('1");
        assertThat(model.get("detailmsg")).asString().contains("CODEINJECTIONPROOF");
    }

    private Map<String, Object> submit(String jsonString) throws Exception {
        MvcResult result = mockMvc.perform(httpsGet("/codeijc").param("jsonString", jsonString))
                .andExpect(status().isOk())
                .andReturn();
        return result.getModelAndView().getModel();
    }
}
