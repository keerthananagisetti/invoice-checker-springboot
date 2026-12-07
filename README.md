# Invoice Checker: <Keerthana Nagisetti>

A web tool for a city council's accounts team, built with **Java 17 and Spring Boot 3**. A clerk uploads a supplier invoice (PDF or scan). AI reads it into structured fields, plain-code rules check those fields, and the clerk sees one of three verdicts with the reasons:

* 🟢 **Checks passed — verify against original**: automated checks passed; the clerk still verifies the document
* 🟡 **Needs a human look**: each warning says exactly what to check
* 🔴 **Do not pay**: blocked (duplicate, totals don't add up, not an invoice, essentials missing). It can't be approved in the tool.

## The problem, in my words

Clerks retype hundreds of invoices a week. Retyping causes errors, and last month one invoice was paid twice. The council doesn't just want faster data entry. It wants **data a clerk can trust**, and to know **when not to trust it**. AI is good at reading messy documents but will sometimes misread, and won't always say so. So the design separates the jobs:

1. **The AI only reads.** It copies what is printed, uses `null` instead of guessing, and reports its confidence per field plus notes on anything odd (handwriting, stamps, corrections).
2. **Plain code decides.** `ValidationService` re-adds every line, checks subtotal + VAT = total, checks dates and VAT rate, compares against already-approved invoices for duplicates and changed bank details, and turns low-confidence readings into review items.
3. **A person approves.** The tool never pays anything. Approving over a warning needs a written note, and Blocked invoices can't be approved at all (enforced on the server, not just in the browser).

## Questions I asked (and the answers), and questions I'd still ask

I had no access to the council, so all questions are still open. The full list, with the assumption I made for each, is in **[QUESTIONS_AND_ASSUMPTIONS.md](QUESTIONS_AND_ASSUMPTIONS.md)**. The ones that matter most:

1. **How exactly did the double payment happen?** Same file twice, a resent "copy"/reminder, or a different invoice number?
2. **Can we read the list of already-paid invoices from the finance system?** Without it, duplicate checks only cover invoices approved through this tool.
3. **May invoice data go to an external AI provider, and has the DPO approved it?**
4. **What makes an invoice approvable?** PO required? Value limits for a second signature? Credit notes?
5. **Can we have 50 real anonymised invoices, especially the worst scans?**

## Assumptions I made

* UK council, GBP, UK VAT rates (0/5/20%), UK day/month dates.
* The tool **assists**: it never sends payments. A named clerk approves each invoice.
* Duplicate = same supplier + same invoice number after normalisation (blocked), or same supplier + same amount within 31 days (review).
* £10,000+ needs a second look (configurable).
* Credit notes, statements and quotes are blocked, not processed.
* Sending invoices to Anthropic's API is acceptable under a commercial agreement (to be confirmed with the DPO). Uploaded files are not stored.
* No login in the prototype. The clerk types a name.

## What I built and how to run it

```
src/main/java/com/council/invoice/
  InvoiceCheckerApplication.java     Spring Boot entry point
  web/InvoiceController.java         REST API (/api/extract, /revalidate, /approve, /approved, /info)
  web/ApiExceptionHandler.java       every error -> {"error": "..."} for the clerk
  service/ValidationService.java     all business rules, in plain readable code
  service/Normalizer.java            supplier-name / invoice-number normalisation for duplicate matching
  service/ClaudeExtractor.java       Claude Messages API via RestClient, forced JSON tool schema
  service/DemoExtractor.java         offline demo mode (no API key needed)
  service/ExtractorConfig.java       selects Anthropic, local Ollama, or demo mode
  model/                             Invoice, LineItem (records), ApprovedInvoice (JPA entity), DTOs
  repo/ApprovedInvoiceRepository.java  Spring Data JPA (H2 database)
src/main/resources/
  application.properties
  static/index.html                  clerk page (plain HTML/JS): upload, preview, verdict, edit, approve
  static/samples/                    11 test invoices (10 PDFs + 1 phone photo)
  samples/demo/*.json                hand-checked correct answers for those invoices
src/test/java/com/council/invoice/
  ValidationServiceTest.java         rules, one test per sample + individual rules
  InvoiceApiTest.java                end-to-end through the REST API (MockMvc, in-memory H2)
tools/SampleMaker.java               regenerates the test PDFs
```

### Requirements

* **JDK 17 or newer** (e.g. Temurin from adoptium.net). Check with `java -version`.
* **Maven 3.9+** (check with `mvn -v`). This Spring Boot project was verified with Java 25.0.4 (Temurin) and Maven 3.10.2. If Maven is not on `PATH`, run the Maven executable directly or use IntelliJ IDEA.
* **Ollama** is optional for local AI mode; install and start Ollama, then pull the `gemma3:4b` model as shown below. Anthropic mode requires an API key; demo mode requires neither.

### Run

```
# Windows PowerShell
# Local AI (no API key; requires Ollama and its Gemma 3 vision model)
ollama pull gemma3:4b
$env:AI_PROVIDER = "ollama"
$env:OLLAMA_MODEL = "gemma3:4b"
mvn spring-boot:run

# Or Anthropic (takes precedence when configured)
$env:ANTHROPIC_API_KEY = "..."
mvn spring-boot:run

# macOS / Linux
ollama pull gemma3:4b
export AI_PROVIDER=ollama
export OLLAMA_MODEL=gemma3:4b
mvn spring-boot:run
```

Open http://localhost:8080 and click one of the 11 test invoice buttons, or drop your own PDF or image.

**Local AI mode** (`AI_PROVIDER=ollama`): sends rendered invoice pages to the locally running Ollama vision model; no API key or external inference service is used. **Anthropic mode** is selected when `ANTHROPIC_API_KEY` is configured and takes precedence. **Demo mode** (`AI_PROVIDER=demo`, the default) returns the hand-checked fixture for bundled samples and is not an AI accuracy test.

**Settings** (environment variables): `AI_PROVIDER` (`demo` or `ollama`; default `demo`), `OLLAMA_MODEL` (default `gemma3:4b`), `OLLAMA_BASE_URL` (default `http://localhost:11434`), `ANTHROPIC_API_KEY`, `CLAUDE_MODEL` (default `claude-sonnet-5-5`), `PORT` (8080), `HIGH_VALUE_THRESHOLD` (10000), `DATABASE_URL` (default H2 file `./data/invoices`).

### Test

```
mvn test
```

The latest run completed with 27 tests passing, 0 failures, and 0 errors. See [VERIFICATION_LOG.md](VERIFICATION_LOG.md) for the exact command, tool versions, local AI results, and per-invoice discrepancies.

### Build a jar

```
mvn package
java -jar target/invoice-checker-1.0.0.jar
```

### Deploy (free)

Render.com free tier: push the repo to GitHub, choose **New → Blueprint** and pick the repo (`render.yaml` + `Dockerfile`). Optionally set `ANTHROPIC_API_KEY` in the dashboard. The free tier's disk is wiped on restart, so the approved list resets. That's fine for a demo; production would point `DATABASE_URL` at a real database.

Live link: _add after deploying_

### API

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/extract` | Raw file body, `Content-Type` pdf/png/jpeg, `X-Filename` header → `{invoice, checks:{status, issues[]}, meta}` |
| POST | `/api/revalidate` | Edited invoice JSON → fresh checks (after a clerk corrects a field) |
| POST | `/api/approve` | `{invoice, clerk, note}` → saved. **409** if blocked; **400** if warnings and no note |
| GET | `/api/approved` | Approved list, newest first |
| GET | `/api/info` | Demo or real-AI mode |

### Design choices

* **Forced tool use (JSON schema) rather than free text**, so the output always maps onto the `Invoice` record. Every field may be `null`, and the prompt forbids calculating or "fixing" values. If the AI silently corrected a wrong total, the arithmetic check could never catch the supplier's error.
* **Rules re-check the AI rather than trusting it.** Severity is chosen per rule. Money not adding up blocks; uncertain reading asks for review.
* **The clerk sees the original next to the fields** and can correct any field, then press *Re-check*.
* **Approval is re-validated on the server** before it's saved.
* **Duplicate matching normalises** names and numbers (`OFFICE SUPPLIES LIMITED` / `INV 10421` matches `Office Supplies Ltd` / `INV-10421`), because the realistic duplicate is a resent copy, not the identical file.
* **Bank-detail change detection**: a cheap check against mandate fraud.
* **Spring Boot** gives standard structure (controller / service / repository), JSON via Jackson, JPA for storage that can move from H2 to the council's own database by configuration, and a clear path to Spring Security with the council's Microsoft 365 sign-in.

### Known limits

* The local Gemma 3 model was exercised on five bundled invoices. It made material errors on the baseline, handwritten correction, faint scan, phone photo, and multi-page sample; see [VERIFICATION_LOG.md](VERIFICATION_LOG.md). These results are not equivalent to Anthropic Claude, but they show this prototype must not be used to approve invoices without checking the original.
* Duplicate and bank checks only see invoices approved **in this tool**, not the finance system's history.
* On invoice 05, the local model missed the handwritten amendment, returned an unsupported total, and left no reader note. The current validator blocked it on arithmetic, but extraction quality and review explanations need improvement.
* No login, no role separation, no field-level audit trail.
* Files holding several invoices are not split. The 11 test invoices are synthetic, so they're cleaner than real scans.

## How I checked it works

See **[VERIFICATION_LOG.md](VERIFICATION_LOG.md)**. The 11 synthetic invoices have hand-checked reference answers; rule tests pin verdicts against those references, not against AI extraction. The log separately records real local Gemma extraction from five originals, including misses and false flags. API tests check the approval flow: approve #1, #4 is then blocked, the server refuses to approve it, and review items need a note.

## How I used AI tools

I used Claude (via Claude Code) as a pair programmer. It drafted the code, the sample-invoice generator and the docs from my design: AI reads and code decides, three verdicts, and server-enforced approval. I first built a plain-Java version and tested it, then ported it to Spring Boot. I reviewed every file. For local evaluation, the product can send invoice page images to Gemma 3 through Ollama and constrain the response to the invoice JSON schema. The separate Anthropic integration remains available when a key is supplied.

## What I'd do next with more time

1. Measure extraction accuracy on 50+ real anonymised invoices across supported models and tune the prompt and rules.
2. Connect duplicate checks to the finance system's paid-invoice history and supplier master file.
3. Spring Security with Entra ID (Microsoft 365) sign-in, a proper audit log, and two-person approval above the limit.
4. Highlight on the preview where the AI read each field.
5. Export approved invoices in the payment system's import format.
6. A batch inbox (watch an email mailbox) with a queue sorted by verdict.

## Demo: <link to a 3–5 minute video>
