package org.t246osslab.easybuggy4sb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Behaviour test for the expression language (OGNL) injection feature
 * ({@code /elijc}). The controller evaluates the user-supplied string as an
 * OGNL expression, so arbitrary expressions are computed. In-process only (no
 * external service); these tests use harmless arithmetic / {@code Math} calls
 * rather than any command execution.
 *
 * <p><strong>Note:</strong> this is a deliberately vulnerable teaching
 * application, so these tests assert that the <em>insecure</em> behaviour still
 * works: a user-supplied expression is evaluated. If a future change stops
 * evaluating the input, these tests fail on purpose to flag that.
 */
public class ElInjectionTest extends AbstractWebTest {

    @Test
    public void evaluatesArithmeticExpression() throws Exception {
        // "8*8" is computed server-side, proving the input is evaluated as an
        // expression rather than treated as data.
        assertThat(evaluate("8*8").get("value")).isEqualTo("64");
    }

    @Test
    public void evaluatesStaticMathCall() throws Exception {
        // The controller rewrites "Math." to the OGNL static-access form "@Math@",
        // so this resolves to java.lang.Math.max(10, 20).
        assertThat(evaluate("Math.max(10,20)").get("value")).isEqualTo("20");
    }

    private Map<String, Object> evaluate(String expression) throws Exception {
        MvcResult result = mockMvc.perform(httpsGet("/elijc").param("expression", expression))
                .andExpect(status().isOk())
                .andReturn();
        return result.getModelAndView().getModel();
    }
}
