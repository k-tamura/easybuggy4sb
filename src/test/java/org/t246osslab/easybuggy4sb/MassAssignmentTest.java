package org.t246osslab.easybuggy4sb;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Tests for the Mass Assignment vulnerability on the user-registration form.
 *
 * <p><strong>Note:</strong> this is a deliberately vulnerable teaching
 * application, so these tests assert that the <em>insecure</em> behaviour still
 * works: the registration endpoint binds the whole model, so over-posting the
 * hidden {@code admin} field as {@code admin=true} must register an
 * administrator account that can then reach admin-only pages. If a future change
 * accidentally "fixes" this, the demo loses its point, and this test fails on
 * purpose to flag that.
 */
public class MassAssignmentTest extends AbstractWebTest {

    @Test
    public void overPostingAdminFlagRegistersAnAdminWhoCanReachAdminPages() throws Exception {
        String uid = "mauser" + System.nanoTime();

        // Register while over-posting admin=true (the mass-assignment flaw).
        register(uid, true)
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("registered"))
                .andExpect(model().attributeExists("escalated"));

        // The escalated account can log in and reach an admin-only page.
        MockHttpSession session = login(uid, "pass1234");
        mockMvc.perform(httpsGet("/admins/main").session(session))
                .andExpect(status().isOk());
    }

    @Test
    public void normalRegistrationCreatesEmployeeWhoCannotReachAdminPages() throws Exception {
        String uid = "empuser" + System.nanoTime();

        // Register normally (admin=false, as the rendered form submits).
        register(uid, false)
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("registered"))
                .andExpect(model().attributeDoesNotExist("escalated"));

        // The ordinary account can log in but is denied an admin-only page.
        MockHttpSession session = login(uid, "pass1234");
        mockMvc.perform(httpsGet("/admins/main").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    /**
     * Submits the registration form and follows the Post/Redirect/Get redirect,
     * returning the rendered result page (where the model is restored). The POST
     * itself is anonymous, so the saved result is not bound to a session and the
     * follow-up GET can read it.
     */
    private ResultActions register(String uid, boolean admin) throws Exception {
        MvcResult post = mockMvc.perform(httpsPost("/massassignment")
                .param("userid", uid)
                .param("email", uid + "@example.com")
                .param("password", "pass1234")
                .param("admin", String.valueOf(admin)))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String resultPage = post.getResponse().getRedirectedUrl();
        return mockMvc.perform(httpsGet(resultPage));
    }
}
