# Questions & Assumptions

I couldn't speak to the council, so below are the questions I would ask, grouped by topic, with what I assumed instead. Each assumption is written so it is easy to change: most are one constant or one environment variable.

## 1. The duplicate payment (the reason this project exists)

| # | Question for the council | What I assumed | Where it lives |
|---|---|---|---|
| 1.1 | How did last month's double payment happen? Same PDF twice? A resent "copy" or reminder? A different invoice number? | All three. I block an exact match on supplier + invoice number, after normalising (`INV-010421` = `inv 10421`, `ACME Ltd` = `Acme Limited`). If the same supplier sends the same amount within 31 days under a different number, I flag it for review. | `ValidationService` step 7, `Normalizer` |
| 1.2 | Where is the list of invoices already paid? Can we query the payment / finance system (e.g. Unit4, Oracle, SAP) for it? | Not available. The tool keeps its own approved list (an H2 database table, `data/invoices`), so it only knows about invoices approved *through this tool*. This is the biggest limit (see README). | `ApprovedInvoice` table |
| 1.3 | How far back should duplicate checks go? | Exact duplicates: forever. Same-amount look-alikes: 31 days. | `ValidationService` |

## 2. Approval rules

| # | Question | Assumption |
|---|---|---|
| 2.1 | What makes an invoice "safe to approve"? Who signs off, and is there a two-person rule above a limit? | The tool never pays anything. It sorts invoices into **Ready / Needs review / Blocked**, and a named clerk always presses Approve. Blocked invoices can't be approved in the tool and must be escalated. |
| 2.2 | What is the high-value threshold for a second check? | £10,000 (`HIGH_VALUE_THRESHOLD`). |
| 2.3 | Do all invoices need a purchase order? ("No PO, no pay"?) | Not enforced. A missing PO is shown as a note only. One-line change to make it blocking. |
| 2.4 | Should a clerk be allowed to approve over a warning? | Yes, but only with a written note of what they checked. The note is stored with the approval. |
| 2.5 | How are credit notes handled? | They are out of scope and **blocked**, so they can't be "approved for payment" by mistake. |

## 3. The invoices themselves

| # | Question | Assumption |
|---|---|---|
| 3.1 | Can we see 50 real, anonymised invoices, including the worst scans? | Not available. I generated 7 synthetic ones covering the failure modes I expect (see VERIFICATION_LOG.md). |
| 3.2 | What share is digital PDF vs scanned paper vs photo? Any multi-page or multi-invoice files? | Mixed. PDFs and images are supported. Multi-invoice files are not split; the AI is asked to note when it sees more than one. |
| 3.3 | Currency and VAT: always GBP? Any reverse-charge (e.g. construction CIS) or zero-rated suppliers? | GBP and UK VAT at 0, 5 or 20%. Anything else is flagged for review. CIS deductions are not modelled. |
| 3.4 | Date format? | UK day/month. When the AI can't tell, it marks the date "medium confidence" and the clerk is asked to check. |

## 4. Data protection, security and IT

| # | Question | Assumption |
|---|---|---|
| 4.1 | May invoice contents be sent to an external AI provider? Is a DPIA needed? Must data stay in the UK? | Yes, assuming a contract with no training on the data (Anthropic's commercial API terms say inputs are not used for training). The tool stores **no files**, only the approved-invoice summary. **This must be confirmed with the council's DPO before live use.** Sole-trader invoices contain personal data. |
| 4.2 | How do staff sign in? (Microsoft 365 / Entra ID?) | No login in the prototype. The clerk types their name. Not acceptable for production. |
| 4.3 | How should approved data reach the payment system: CSV export, API, or retyping? | Out of scope. Approved records are JSON, ready to map to an import format. |
| 4.4 | Accessibility requirements? | The public-sector accessibility regulations (WCAG 2.2 AA) apply. I used labelled inputs, keyboard upload and text alongside the colours, but have not run a formal audit. |
| 4.5 | Volume and budget? | Hundreds a week, about 1,000 a month. At a few pence per page this costs tens of pounds a month in AI fees. Not verified against a real price quote. |

## 5. Fraud

| # | Question | Assumption |
|---|---|---|
| 5.1 | Do you hold a supplier master file (bank details, VAT number) we can check against? | No. I compare bank details against the last approved invoice from the same supplier and flag any change. This is the classic mandate-fraud pattern. |
| 5.2 | What is the current process when a supplier changes bank details? | The flag tells the clerk to call back on a number already on file, never one on the invoice. |
