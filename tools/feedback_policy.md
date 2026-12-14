# Standalone feedback receiver policies

Without `--policy`, `feedback_server.py` serves the existing Salut v1 contract at
`/v1/feedback` with `application/vnd.salut.feedback` for image requests.
A policy replaces that contract for one receiver. It adds no route to Salut.

For a separate instance, save this example as `policy.json` and use
`python3 feedback_server.py --bind 127.0.0.1 --database site.sqlite --policy policy.json`.
Keep the file under operator control and free of secrets. The receiver reads it
once before opening the database or binding a socket. Restart to apply edits.
Invalid files, repeated `--policy`, or combining it with `--per-ip` or
`--global-limit` stop startup.

```json
{
  "version": 1,
  "path": "/site/feedback",
  "fields": {
    "screen": 80,
    "description": 6000,
    "appVersion": 64,
    "platformVersion": 32,
    "steps": 4000
  },
  "required": ["description", "appVersion"],
  "max_body": 16384,
  "max_images": 0,
  "max_image_bytes": 1048576,
  "max_image_pixels": 4000000,
  "per_ip": 5,
  "total": 60
}
```

## Validation

Use a UTF-8 JSON object with exactly the keys shown. All keys must be unique
at every level. Every number must be a JSON integer (no booleans, fractions,
exponents or numeric strings). Bounds are inclusive.

* `version` must equal 1.
* `path` must fully match `(/[A-Za-z0-9_-]+)+`, at most 256 characters.
  `/healthz` is reserved. Paths are case sensitive. No trailing slash,
  dot segments, escapes, query or fragment are allowed.
* `fields` maps a subset of the following names to positive character limits.
  The maxima are `screen` 80, `function` 200, `description` 6000, `steps` 4000,
  `expected` 4000, `appVersion` 64 and `platformVersion` 32. Portable policies
  cannot declare `androidVersion`, identifiers or the three core keys.
* `required` is an array of distinct declared field names including
  `description`. Each must be present and nonempty after normalization.

| Key | Range | Meaning |
| --- | --- | --- |
| max_body | 1–32768 | JSON bytes in either submission format |
| max_images | 0–3 | Zero disables binary submissions |
| max_image_bytes | 1–5242880 | Bytes per image, required even when disabled |
| max_image_pixels | 1–16000000 | Width times height per image, required even when disabled |
| per_ip | 1–10 | Requests per client per 60-second window |
| total | 1–120 | Requests across all clients per 60-second window |

## Wire format

Send POST requests with a single decimal Content-Length and one Content-Type,
without Transfer-Encoding. JSON must use UTF-8 and unique keys.

* POST to the exact configured path with `application/json`. Include integer
  `schemaVersion` 1, a string `reportId` parsed and canonicalized by Python
  `uuid.UUID`, and `kind` equal to `bug` or `enhancement`. Generate a fresh
  random canonical UUIDv4 for each report so status checks work. Only declared
  text fields may accompany these keys. Values must be strings. Convert CRLF
  and CR to LF, normalize to NFC, then strip surrounding whitespace. Reject
  surrogates and count Unicode code points after normalization. The normalizer
  emits the three core keys followed by text in declaration order, filling
  missing optional values with empty strings. SQLite uses sorted JSON for
  stable comparisons. An identical retry returns 202 after commit. Reusing
  the UUID with different normalized content or image bytes returns 409.
* If enabled, `application/vnd.feedback` carries the same JSON followed by
  one to `max_images` static PNG or JPEG files. Prefix each block, including
  JSON, with its positive byte length as an unsigned big-endian 32-bit integer.
  No trailing bytes are allowed outside the frames. Install Pillow for image
  decoding. Set the proxy body ceiling to accommodate
  `4 + max_body + max_images * (4 + max_image_bytes)` for binary submissions.
  Invalid input returns 400, oversized bodies or JSON envelopes return 413.
* POST to the path plus `/status` with only `{"reportId":"<canonical UUIDv4>"}`
  as JSON, at most 128 bytes. A committed report returns 200, an unknown one
  returns 404. Status and submissions have separate rate counters (429 with
  Retry-After 60). GET `/healthz` remains fixed.

## Embedding and isolation

Call `load_policy(filename)` or `validate_policy(config)` on an already decoded
dictionary (ensure duplicate keys were rejected while decoding). Pass the
immutable result to `Server(address, database, policy=policy)` or
`normalize(value, policy)`. Invalid configuration raises ValueError, and file
access errors raise OSError. Each server has independent counters and slots.
Use separate database files to isolate reports and status lookups.

Keep access logs disabled and enforce body and time limits at the HTTPS proxy.
Only explicitly trusted proxies may supply the client address and must overwrite
`X-Salut-Client-IP`. Never put credentials in the receiver. Run one separate
`feedback_delivery.py` worker per database with its token file and the matching
receiver module. The worker reads the outbox without a policy file.
