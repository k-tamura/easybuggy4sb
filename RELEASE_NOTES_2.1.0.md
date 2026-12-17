## EasyBuggy Boot 2.1.0

The first feature release since 2.0.0. It adds new vulnerability lessons
(including an LLM/RAG scenario and a ReDoS attack) and folds in the 2.0.1 patch.
Existing lessons are unchanged.

### New vulnerabilities

- **Broken Access Control in RAG** — an LLM document assistant backed by a
  retrieval corpus (`rag/docs`) that leaks documents the current user should not
  be able to read.
- **XPath Injection** — via a legacy `tomcat-users.xml`-style login.
- **Mass Assignment** — binding request parameters straight onto the model lets
  a user escalate their own role. Login now carries user roles so the impact is
  visible.
- **ReDoS (email-address validation)** — a new feature with a catastrophic-
  backtracking regular expression in an email-address validator. Input length
  vs. processing time grows exponentially. (The existing "regular expression
  delay" performance sample is kept, unchanged.)

### Changes to existing features

- LDAP / XPath Injection **CTF flags are now revealed only to the attacking
  session**, not globally.
- The **Pivoting** feature's JSPs now have copy buttons.
- The browser's **Back / Forward buttons work reliably** across the app
  (post/redirect/get handling).

### Fixes (folded forward from 2.0.1)

- Standalone (`java -jar ROOT.war`) **file-upload** feature fixed.
- Derby-backed **"get all records"** JSP fixed.

### Quality

- Added MockMvc-based tests for the self-contained features.

### Downloads

- **`ROOT.war`** — the executable WAR. Run with `java -jar ROOT.war`, or via the
  standalone Docker image `tamura246/easybuggy-boot`.
- **`easybuggy-boot-standalone-linux-x64.tar.gz` /
  `easybuggy-boot-standalone-windows-x64.zip`** — self-contained bundles with a
  Java 8 runtime included, so **neither Docker nor a Java installation is
  required**. Unpack and run `./run.sh` (Linux) or `run.bat` (Windows), then open
  `https://localhost:8443/`. These run the self-contained lessons (embedded Derby
  / LDAP); features needing Keycloak, Ollama, the attacker app or MySQL require
  the Docker Compose stack.

---

### Note for readers of *脆弱性を攻撃してみよう！*

The book is written and verified against **2.0.0** as the reference version,
which remains **frozen**. For following the book, however, we recommend the
latest **2.0.x** patch — currently **2.0.1** — which is 2.0.0 plus bug fixes
only: the lessons, pages and specs are identical, so everything in the book
still matches, but a few fixes (standalone file upload, Derby "get all records")
are included.

- **Standalone image / `java -jar`:** this is where the 2.0.1 fixes live. Use
  `docker run --rm -p 443:443 tamura246/easybuggy-boot:2.0.1`, or the `2.0.1`
  release's `ROOT.war`. (The tag-less image and `:latest` now point to 2.1.0, so
  pin `:2.0.1`.)
- **docker compose:** the book's `docker-compose.yml` already uses the moving
  `:2.0` tag, which points at the latest 2.0.x — so you are already on the 2.0.1
  fixes with no change needed.
- **Build from source:** check out the `2.0.1` tag.

The features the book covers are unchanged in 2.1.0 as well (including the
「正規表現による遅延」 performance sample); 2.1.0 only adds new lessons on top.
