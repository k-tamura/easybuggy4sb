package org.t246osslab.easybuggy4sb;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

/**
 * Authorization regression tests for the admin / employee role model backed by
 * the LDAP {@code employeeType} attribute.
 *
 * <ul>
 * <li>Admin-only pages ({@code /admins/main}, {@code /serverinfo}) require the
 * admin role.</li>
 * <li>A non-admin who is denied is sent back to the login page (302 to
 * {@code /login}), not shown a 403 Whitelabel page.</li>
 * <li>Other {@code /admins/*} features are reachable by any authenticated
 * user; an administrator is a superset and can reach everything.</li>
 * </ul>
 *
 * <p>Accounts come from {@code server.ldif}: {@code admin} (role admin) and
 * {@code ichiro} (role employee), both with password {@code password}.
 */
public class AuthorizationTest extends AbstractWebTest {

    @Test
    public void unauthenticatedUserIsRedirectedToLogin() throws Exception {
        mockMvc.perform(httpsGet("/admins/main"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    public void adminCanReachAdminOnlyPages() throws Exception {
        MockHttpSession session = login("admin", "password");
        mockMvc.perform(httpsGet("/admins/main").session(session))
                .andExpect(status().isOk());
        mockMvc.perform(httpsGet("/serverinfo").session(session))
                .andExpect(status().isOk());
    }

    @Test
    public void employeeIsDeniedAdminOnlyPages() throws Exception {
        MockHttpSession session = login("ichiro", "password");
        mockMvc.perform(httpsGet("/admins/main").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
        mockMvc.perform(httpsGet("/serverinfo").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    public void employeeCanReachNonAdminFeature() throws Exception {
        MockHttpSession session = login("ichiro", "password");
        mockMvc.perform(httpsGet("/admins/denialofwallet").session(session))
                .andExpect(status().isOk());
    }
}
