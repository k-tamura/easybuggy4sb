## EasyBuggy Boot 2.1.1

A feature release on the 2.1 line. It adds several new vulnerability lessons —
including three LLM / AI-era scenarios — plus a new non-security trouble and a
couple of small front-end fixes. Existing lessons are unchanged.

### New vulnerabilities

- **Insecure Deserialization (Remember Me)** — the login "Remember Me" feature
  deserializes an attacker-controllable token, allowing arbitrary object
  deserialization. Confined to its own dedicated login page so the lesson stays
  self-contained.
- **RAG poisoning (indirect prompt injection)** — an LLM document assistant is
  steered by malicious instructions planted in the retrieved corpus, rather than
  by the user's own prompt.
- **Excessive Agency (OWASP LLM06)** — the assistant performs a consequential
  action (registering an FAQ entry that is written to disk) derived from
  untrusted input, without authorization or a confirmation step.
- **Server-Side Template Injection (SSTI)** — an e-mail-template preview feeds
  the user-supplied string straight into the Thymeleaf engine, so template
  expressions (for example `${7*7}`) are evaluated on the server.

### New trouble (non-security)

- **Double submission (online shop order)** — re-posting an order form creates
  duplicate orders. Forms across the app are now guarded against accidental
  double submission.

### Other changes

- Bootstrap CDN links now point at **cdnjs** instead of the shut-down maxcdn host.
- JavaScript libraries are loaded only on the pages that actually use them.
