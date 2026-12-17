EasyBuggy Boot - Standalone (no Java installation required)
===========================================================

This bundle contains everything needed to try EasyBuggy Boot on a single
machine. A Java 8 runtime (JRE) is already included, so you do NOT need to
install Java.

EasyBuggy Boot is a DELIBERATELY VULNERABLE application for learning about
bugs and vulnerabilities. Run it only on your own machine / an isolated
network. Never expose it to the Internet.

--------------------------------------------------------------------
How to run
--------------------------------------------------------------------
Linux:
    ./run.sh

Windows:
    double-click run.bat   (or run it from a command prompt)

Then open in your browser:
    https://localhost:8443/

The certificate is self-signed, so the browser will show a security
warning the first time. Choose "Advanced" -> "proceed" to continue.

To stop: press Ctrl+C (Linux) or close the window (Windows).

--------------------------------------------------------------------
Changing the ports
--------------------------------------------------------------------
Default ports are 8443 (HTTPS) and 8080 (HTTP, redirects to HTTPS),
chosen so that no administrator/root privileges are required.

To use different ports, set environment variables before launching:
    Linux:    HTTPS_PORT=9443 HTTP_PORT=9080 ./run.sh
    Windows:  set HTTPS_PORT=9443 & set HTTP_PORT=9080 & run.bat

--------------------------------------------------------------------
What works in standalone mode
--------------------------------------------------------------------
This bundle runs against an in-memory Derby database and an embedded
LDAP server, so most features work out of the box:
  - Errors / Exceptions / Performance / Memory demos
  - XSS, SQL Injection, LFI, Command Injection
  - File-upload demos: the upload form and the grayscale image
    conversion work (the uploaded image is shown back).

The following require the full Docker Compose stack and are DISABLED here:
  - OpenID Connect / OAuth login              (needs Keycloak)
  - Attacker-app-linked scenarios             (needs the attacker app)
    (e.g. parts of CSRF / clickjacking / open redirect / XXE-SSRF)
  - LLM / Denial-of-Wallet features           (needs Ollama)
  - Mail sending                              (needs an SMTP server)
  - "Pivoting" exploit of the file-upload feature (needs Docker):
    it relies on uploading a JSP web shell and executing it to reach
    the MySQL database. In this bundle the app is packaged as a war,
    so uploaded JSPs are not compiled/executed, and the shell targets
    the Compose MySQL host; both need the full Docker Compose stack.

For the complete experience, use the Docker Compose setup instead.

--------------------------------------------------------------------
Notes
--------------------------------------------------------------------
- Data (mini-CTF progress) is stored under ./data, logs under ./logs.
- On macOS/Windows, the OS may warn about an unsigned app the first time.
- The bundled JRE is Eclipse Temurin (OpenJDK) 8, redistributed under
  GPLv2 with the Classpath Exception.
