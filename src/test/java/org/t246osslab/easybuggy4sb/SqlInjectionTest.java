package org.t246osslab.easybuggy4sb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.t246osslab.easybuggy4sb.core.model.User;

/**
 * Behaviour test for the SQL injection feature ({@code /sqlijc}), backed by the
 * embedded Derby {@code users} table (no external service).
 *
 * <p><strong>Note:</strong> this is a deliberately vulnerable teaching
 * application, so these tests assert that the <em>insecure</em> behaviour still
 * works. If a future change accidentally fixes it, the demo loses its point and
 * these tests fail on purpose to flag that.
 */
public class SqlInjectionTest extends AbstractWebTest {

    @Test
    public void legitLoginReturnsOnlyTheMatchingPublicUser() throws Exception {
        List<User> users = queryUsers("mark@gmail.com", "password");
        assertThat(users).hasSize(1);
        assertThat(users.get(0).getSecret()).isEqualTo("2948375610"); // Mark's secret
    }

    @Test
    public void injectionInPasswordLeaksEveryUser() throws Exception {
        // The password is concatenated straight into the WHERE clause, so
        // "' OR '1'='1" makes the whole condition true and returns every row,
        // including the non-public administrator accounts.
        List<User> users = queryUsers("mark@gmail.com", "' OR '1'='1");
        assertThat(users.size()).isGreaterThan(1);
        assertThat(users).extracting(User::getSecret)
                .contains("4839201746"); // admin's secret, whose row is ispublic='false'
    }

    @SuppressWarnings("unchecked")
    private List<User> queryUsers(String mail, String password) throws Exception {
        MvcResult result = mockMvc.perform(httpsGet("/sqlijc")
                .param("mail", mail)
                .param("password", password))
                .andExpect(status().isOk())
                .andReturn();
        Object userList = result.getModelAndView().getModel().get("userList");
        assertThat(userList).as("userList in model").isNotNull();
        return (List<User>) userList;
    }
}
