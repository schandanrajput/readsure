# <img src="src/main/resources/static/img/icon-180.png" width="40" alt=""> ReadSure

**Documents read, checked and trusted.**

**Live demo:** https://readsure.onrender.com (sign-in details on request; the free server sleeps, so the first visit can take a minute or two)

ReadSure reads invoices, checks that the numbers add up, sends doubtful ones to a person, and answers questions about the documents with sources, or says "I don't know".

Java 17 · Spring Boot 3 · Spring Security · Spring Data JPA · Thymeleaf · PDFBox · Gemini (optional)

> All data in this repo is generated and fake. Do not upload real invoices to a public demo.

## What it does

1. **Extract** - rule-based reader (works offline) or Gemini JSON extraction when `GEMINI_API_KEY` is set. Each field gets a confidence score.
2. **Validate** - line amount = qty × unit price, subtotal = sum of lines, subtotal + tax = total, date checks.
3. **Review queue** - a document with any failed check, or confidence below 0.85, goes to a person. Reviewers edit and approve; every action is written to an audit trail.
4. **Ask** - RAG over the documents: chunking, BM25 ranking, optional Gemini embeddings with rank fusion, answers with citations, refusal when nothing relevant is found. A chat widget is on every page.
5. **GST match** - compares the invoices ReadSure has accepted ("our books") with a supplier statement and explains each difference: GST amount differs, invoice number mistyped, different month, supplier has not reported it, reported but not in our books. It suggests *Accept* only when everything agrees and otherwise *Keep pending*, quotes the rule each case rests on, and drafts a message to the supplier. A person decides, and every decision is audited. The matching is deterministic code, not a model, so each rule is unit-tested.
6. **Investigate (agent)** - on any GST finding, an agent runs read-only checks (related invoices, supplier history, our copy, claim deadline, rules) and drafts a conclusion. With `GEMINI_API_KEY` the model chooses the next check; without it a fixed rule-guided plan runs. Limits are enforced in code: listed tools only, each once, at most 6 model calls, no suggesting acceptance of a mismatch, and model text containing a money figure no tool returned (written with `Rs`/`INR` or two decimals) is discarded. Every step is shown and saved. It changes and sends nothing. The loop is tested with a fake model; it has not been evaluated with a real one.
7. **Evaluate** - the `/eval` page scores the system on 40 generated invoices with known answers (8 have a wrong printed total on purpose).

## Measured results (offline mode, generated data)

| Metric | Result |
|---|---|
| Field accuracy | 100% (40 invoices) |
| Wrong printed totals flagged for review | 8 / 8 |
| **Silent errors** (wrong but auto-accepted) | **0** |
| Right document in top 3 | 100% |
| Answer contains correct value | 100% |
| Off-topic questions refused | 4 / 4 |
| GST: injected problems given the right reason | 50 / 50 (34 real mismatches) |
| **GST unsafe accepts** (real mismatch suggested for acceptance) | **0** |

GST limits: the supplier statement is a simple CSV (`supplier,invoice_no,invoice_date,taxable_value,gst_amount`), not the GST portal's own GSTR-2B file, and the CGST/SGST/IGST split is not modelled. The rule summaries are paraphrases for orientation, not tax advice, and need checking by a chartered accountant. No real taxpayer data is used.

Be careful with these numbers: the generated invoices come from three fixed layouts, so they show the pipeline and safety checks work. They are **not** a claim about accuracy on real-world invoices. The Gemini path is not covered by the automated tests.

## Run it

```
mvn spring-boot:run
```

Open http://localhost:8080. Local demo accounts (the live site uses different passwords): `demo / demo123` (can approve), `viewer / viewer123` (read only).
Optional: `set GEMINI_API_KEY=...` before starting to turn on Gemini. Override passwords with `DEMO_PASSWORD`, `VIEWER_PASSWORD`, `ADMIN_PASSWORD` (the admin account has no default password).

```
mvn test
```

## Safety choices

- API key is read from an environment variable, sent in a header, never logged or committed.
- Rate limits on questions and uploads; input length limits; 2 MB upload cap.
- CSV export neutralises formula injection (`=`, `+`, `-`, `@`).
- Model output is rendered as text only, never as HTML.
- Role-based access: viewers cannot approve or reject.
- In-memory database: data disappears on restart.

## Deploy (free)

`render.yaml` and `Dockerfile` are included. On Render: New → Blueprint → pick this repo → add `GEMINI_API_KEY` as a secret (optional). The free tier sleeps after idle time, so the first request can take about a minute.

## Layout

```
gst/       reconciler, investigation agent, rule notes, statement CSV, findings, evaluation
extract/   rule-based + Gemini readers, PDF text
validate/  cross-field checks and confidence scoring
rag/       chunking, BM25, fusion, grounded answers
eval/      fake data generator and evaluation harness
web/       Thymeleaf pages and JSON API
```
