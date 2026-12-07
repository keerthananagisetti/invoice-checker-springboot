# Verification log

## Spring Boot build and tests (2026-12-07)

* Project: Spring Boot **3.3.5**, configured for Java 17.
* Java: **25.0.4**, Eclipse Temurin (`25.0.4+7-LTS`).
* Maven: **3.10.2**. `mvn` was not on `PATH`; Maven was run from its existing Windows installation.
* Exact command, from the project root in PowerShell:

  ```powershell
  & 'C:\Users\Nagisetti Keerthana\Downloads\apache-maven-3.10.2-bin\apache-maven-3.10.2\bin\mvn.cmd' test
  ```

* Final result: **BUILD SUCCESS** — 27 tests, 0 failures, 0 errors, 0 skipped. `InvoiceApiTest`: 7 tests; `OllamaExtractorTest`: 1 test; `ValidationServiceTest`: 19 tests.
* The API integration tests use demo mode and an in-memory H2 database. The concurrent-approval regression test made two simultaneous `/api/approve` calls with the same normalized identity: one returned 200, the other 409, and exactly one approval was stored. The database uniqueness conflict was exercised. The Ollama adapter test verifies local request construction and structured response mapping; it is separate from the five real inference runs below.
* The existing file-backed H2 ledger at `data/invoices.mv.db` contained **0 approved invoices** when checked before the schema change. After the change, the app started successfully against that same database and `/api/approved` still returned 0 records.

The earlier result below is historical and is not the Spring Boot suite:

```text
Historical plain-Java version, 2026-12-05: ./test.sh — 27 passed, 0 failed.
```

## Real-AI extraction verification (2026-12-07)

The challenge did not provide an Anthropic key. Rather than pass off demo fixtures as AI output, I added a local inference option and ran the actual Spring Boot `/api/extract` endpoint against the bundled synthetic originals.

* **Provider/model:** Ollama `gemma3:4b` vision model, downloaded to and run on this machine. PDF pages are rendered locally with PDFBox and sent to the local Ollama service; the phone photo is also sent only to local inference. No invoice or credential was sent to an external inference API.
* **Real-mode check:** `GET /api/info` returned `{"extractor":"ollama:gemma3:4b","demo":false,"high_value_threshold":10000.0}`.
* **Command configuration:** set `AI_PROVIDER=ollama`, `OLLAMA_MODEL=gemma3:4b`, and left `ANTHROPIC_API_KEY` unset; run `mvn spring-boot:run`. Each invoice was posted as its actual PDF/JPEG bytes to `/api/extract`.
* **Runtime:** CPU-only local inference; each one-page invoice took about 113–119 seconds and the two-page invoice about 223 seconds. `ollama ps` reported 100% CPU and roughly 2.9 GB model memory. The host had 15.7 GB visible RAM; free memory fell to about 0.5 GB while the model was loaded. This small model is slow and its results below show significant extraction errors.
* **Source check:** expected values were compared with the bundled hand-checked JSON and the actual source documents. The PDFs' contents were inspected directly; the phone-photo JPEG was visually inspected.
* **Repeat run:** the five requests were run again from PowerShell. All five returned the same extracted values, issue flags, and verdicts as the first run; the second-run timings are recorded below.

### 05 — handwritten amendment (tested first)

* **Expected:** City Catering Co; `CC-2231`; invoice `2026-11-28`, due `2026-12-28`. One buffet line: 1 × £1,208.33 = £1,208.33. Subtotal £1,208.33; VAT 20%, £241.67. The source prints £1,450.00 struck through and has **£1,540.00 handwritten** as the amendment.
* **Extracted:** City Catering Co; **`CC-231`** (incorrect); invoice date correct; due date missing. Buffet line was correct. Subtotal, VAT rate, VAT amount, currency, and other bank/PO fields were missing. Total was **£1,469.00**, which is neither the struck-through nor handwritten amount. `reader_notes` was empty; total confidence was low.
* **Error flags/verdict:** The validator flagged that line items (£1,208.33) did not match extracted total (£1,469.00), and gave a low-confidence review issue. It did **not** flag the invoice-number error, missing due date, or specifically mention the handwritten amendment. Expected `BLOCKED`; observed `BLOCKED`. The observed verdict did not permit approval, so it was not a green/misleading approval, but the model missed the key amendment and returned a third, unsupported total. **This is a serious extraction failure.**
* **Time:** 107.09 seconds (repeat run; first run 118.55 seconds).

### 01 — clean baseline

* **Expected:** Office Supplies Ltd; `INV-10421`; invoice `2026-11-03`, due `2026-12-03`. Copier paper 20 × £4.50 = £90.00; pens 10 × £2.40 = £24.00; toner 2 × £68.00 = £136.00. Subtotal £250.00; VAT 20%, £50.00; total £300.00.
* **Extracted:** Vendor, invoice number, invoice date, descriptions, quantities, and total were correct. Due date, subtotal, VAT rate/amount, currency, bank fields, and PO were missing. Unit prices were read as **£450, £240, and £688** instead of £4.50, £2.40, and £68.00; line totals were **£900, £240, and £136** instead of £90, £24, and £136.
* **Error flags/verdict:** It flagged all three quantity × unit-price discrepancies and the line-sum (£1,276) versus total (£300) mismatch. It did not flag the missing due date or other missing header fields. Expected `READY`; observed `BLOCKED`. The major amount errors were caught.
* **Time:** 114.68 seconds (repeat run; first run 118.71 seconds).

### 02 — faint scan

* **Expected:** Greenway Grounds Ltd; `GG/2026/118`; invoice `2026-11-14`; no printed due date, payment terms 30 days. Grass cutting 12 × £85 = £1,020; hedge reduction 1 × £340 = £340. Subtotal £1,360; VAT 20%, £272; total £1,632.
* **Extracted:** Vendor (uppercase), invoice number, invoice date, line descriptions, quantities, unit prices, and line totals were correct. Due date was correctly null, but payment terms were omitted. The model returned **£1,360 as total** (the source subtotal), and omitted subtotal, VAT rate/amount, currency, PO, bank data, and scan/stamp notes. It marked total confidence low.
* **Error flags/verdict:** Since line sum and its extracted total both equal £1,360, it did not identify that the source total is £1,632. It did flag that subtotal/VAT were missing and the total could not be fully checked, and flagged low confidence. Expected `NEEDS_REVIEW`; observed `NEEDS_REVIEW`. Review was appropriate, but the specific £272 total under-read was not identified.
* **Time:** 105.58 seconds (repeat run; first run 112.82 seconds).

### 08 — phone photo

* **Expected:** Hillside Hardware; `HH-5521`; invoice `2026-11-26`; no due date. Padlock 6 × £12.50 = £75; chain 2 × £18.75 = £37.50. Subtotal £112.50; VAT 20%, £22.50; total £135.
* **Extracted:** Vendor, invoice number/date, both line descriptions, quantities, unit prices, line totals, and total £135 were correct. Subtotal, VAT rate/amount, currency, PO, bank details, and photo/shadow note were missing. It marked total confidence high despite not extracting the subtotal or VAT and did not report uncertainty about the obscured bank details.
* **Error flags/verdict:** The validator reported that line items (£112.50) did not match total (£135) and **blocked** the invoice. That is a misleading arithmetic flag: the source's £112.50 subtotal plus £22.50 VAT correctly equals £135; the extraction omitted the tax fields. It did not surface the expected bank-detail review. Expected `NEEDS_REVIEW`; observed `BLOCKED`. The block is conservative, but its reason is a false positive and the missing bank uncertainty was not flagged.
* **Time:** 99.61 seconds (repeat run; first run 117.10 seconds).

### 09 — two-page invoice

* **Expected:** Northern Print Services Ltd; `NPS-3390`; invoice `2026-11-18`, due `2026-12-18`. Eight lines: 5,000 A5 leaflets × £0.04 = £200; 200 A3 posters × £0.85 = £170; 2,000 business cards × £0.03 = £60; 2 banners × £45 = £90; 300 booklets × £1.20 = £360; 1,000 envelopes × £0.05 = £50; 6 design hours × £35 = £210; 1 delivery × £25 = £25. Subtotal £1,165; VAT 20%, £233; total £1,398.
* **Extracted:** Vendor, invoice number/date, and six lines were correct: 5,000 × £0.04 = £200; 200 × £0.85 = £170; 2,000 × £0.03 = £60; 2 × £45 = £90; 300 × £1.20 = £360; 1,000 × £0.05 = £50. It **missed page 2's design-work (6 × £35 = £210) and delivery (1 × £25 = £25)**, the due date, subtotal, VAT rate/amount, currency, PO, and bank details. Total £1,398 was correct but marked low confidence.
* **Error flags/verdict:** It flagged the extracted six-line sum (£930) versus total (£1,398), which exposed the incomplete line list, and flagged low total confidence. It did not name the two missing lines. Expected `READY` if all pages were read; observed `BLOCKED`. The omitted-page error was caught by arithmetic.
* **Time:** 206.02 seconds (repeat run; first run 223.43 seconds).

**Summary:** 5 unique invoices were each run twice through the local real-AI endpoint, with matching outputs and verdicts across runs. Every case had at least one significant omission or error; the validator caught some by arithmetic, but missed the faint scan's wrong total and the phone photo's bank-detail uncertainty. The local model results are genuine inference, not demo fixtures, but are **not Anthropic/Claude results** and do not establish that a larger hosted model would have the same accuracy. These results also show the tool is not yet safe to treat as an approvability guarantee; clerks must verify every field against the original.

## Duplicate-approval database migration

Approved invoices now persist supplier and invoice-number keys using the existing `Normalizer` rules, with a named database uniqueness constraint across both keys. On startup, `ApprovedInvoiceIdentityMigration` backfills these keys for existing approvals, then makes the columns non-null. It does not delete or merge approvals.

With the current Hibernate `ddl-auto=update` setup, the new columns are initially nullable so they can be added to a populated H2 table. If legacy records normalize to the same identity, startup logs their record IDs and normalized identity and aborts before backfilling or accepting approvals. Required operator step: back up the database, review the listed IDs, then apply a documented, audit-preserving reconciliation (for example, retain superseded rows in an archive rather than deleting them) before restarting. The application does not remove or merge existing records automatically. No legacy approvals or duplicate groups were present in the inspected local database (0 approvals), and startup against the migrated file-backed database succeeded.

## UI verdict wording

The green UI label now reads **“Checks passed — verify against original”**. The backend `READY` status and approval rules are unchanged.
