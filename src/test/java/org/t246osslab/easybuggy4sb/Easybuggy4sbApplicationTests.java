package org.t246osslab.easybuggy4sb;

import org.junit.Test;

/**
 * Verifies that the Spring application context starts up. It extends
 * {@link AbstractWebTest} so that it shares the one context configuration used
 * by all web tests (see that class for why a single configuration matters for
 * the fixed-port embedded LDAP server).
 */
public class Easybuggy4sbApplicationTests extends AbstractWebTest {

	@Test
	public void contextLoads() {
	}

}
