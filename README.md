# Model Access Gateway (P1)

A concurrent HTTP/1.1 gateway written in Java 21 that regulates access to a language-model service using per-user, tier-based rate limiting. The gateway integrates three backend protocols (RFC 868 Time, WHOIS, and Redis RESP2) to decide whether a chat request should be forwarded to a local fake language model (fLLM).

Developed as a computer networking course project (CSC 138), this application demonstrates low-level socket programming, byte-accurate protocol parsing, concurrent service composition, and atomic operations on shared remote state.

## Features

- TCP socket-based HTTP/1.1 server with one virtual thread per client connection.
- Manual HTTP request parsing, CRLF framing, case-insensitive header handling, and duplicate-header detection.
- Fixed 60-second usage windows derived from an RFC 868 Time service.
- Account-tier lookup through a simplified WHOIS registry.
- Atomic per-user usage counting through Redis-compatible `INCR` commands encoded in RESP2.
- Concurrent WHOIS and Redis requests using Java executors and futures.
- Conditional forwarding to an OpenAI-compatible local fLLM endpoint.
- HTTP error responses, UTF-8 response bodies, and socket cleanup.

## Architecture

```mermaid
flowchart TD
    A[HTTP client] --> B[Gateway: parse and validate request]
    B --> C[Time service: obtain usage window]
    C --> D[Build Redis usage key]
    D --> E[WHOIS: account tier]
    D --> F[Redis: atomic INCR]
    E --> G{Attempt within tier limit?}
    F --> G
    G -->|Yes| H[fLLM: generate response]
    G -->|No| I[429 Too Many Requests]
    H -->|Success| J[200 OK]
    H -->|Failure| K[502 Bad Gateway]
```

The gateway acts as an HTTP **server** to incoming clients and as a **client** to the four backend services. Time must complete before the Redis key can be constructed. WHOIS and Redis are then submitted independently before either result is retrieved, allowing their network waits to overlap. The fLLM is contacted only when the request passes the rate-limit check.

## Technologies and protocols

| Component                | Technology / protocol                        | Purpose                                                          |
|--------------------------|----------------------------------------------|------------------------------------------------------------------|
| Gateway                  | Java 21, `ServerSocket`, `Socket`            | Accept and process HTTP requests                                 |
| Concurrency              | Virtual threads, `ExecutorService`, `Future` | Handle clients and overlap independent backend calls             |
| Time                     | RFC 868 over TCP                             | Read an unsigned, big-endian, four-byte timestamp                |
| WHOIS                    | ASCII over TCP                               | Retrieve the user's account tier; response ends at EOF           |
| Redis-compatible service | RESP2 over TCP                               | Increment and return the shared usage counter                    |
| fLLM                     | HTTP and JSON                                | Generate a plain-text chat response through the supplied adapter |

## Rate limiting

Each request is associated with a Redis key in the following format:

```text
usage:<window>:<UserID>
```

The window is calculated using integer division of the unsigned RFC 868 timestamp (seconds since January 1, 1900) by 60. For example, `usage:42:alice` identifies Alice's usage counter for window 42.

| Account tier                      | Attempts allowed per window | First denied attempt |
|-----------------------------------|----------------------------:|---------------------:|
| DEFAULT (including unknown users) |                           3 |                    4 |
| REGISTERED                        |                          10 |                   11 |

The gateway uses the value returned by `INCR` as the request's attempt number. Attempts at or below the tier limit are approved; attempts above the limit receive HTTP 429. Denied requests still consume an attempt. Completed increments are not rolled back when a later backend fails.

Using an atomic Redis operation avoids the lost-update race associated with a separate `GET`, local increment, and `SET` sequence.

## Getting started

### Requirements

- Java Development Kit (JDK) 21 or newer
- Bash for the supplied service launcher
- `curl` for the example requests
- The supplied course backend services and fLLM JAR

### Project structure

The original course distribution is organized as follows:

```text
.
├── Gateway.java
├── README.md
├── PROMPT.md
├── start.sh
└── services/
    ├── time/
    ├── whois/
    ├── redis-resp/
    └── fllm/
        └── eliza-provider.jar
```

### Run locally

From the project directory, start the supplied backend services in a terminal:

```bash
bash start.sh
```

Leave the services running. Open another terminal in the same directory and start the gateway:

```bash
java Gateway.java
```

The default endpoint is `http://127.0.0.1:8080/chat`. Use `Ctrl-C` in each terminal to stop the gateway and the backend services when finished.

### Default service endpoints

| Service | Host      |  Port |
|---------|-----------|------:|
| Gateway | 127.0.0.1 |  8080 |
| Time    | 127.0.0.1 | 21037 |
| WHOIS   | 127.0.0.1 | 21043 |
| Redis   | 127.0.0.1 | 21379 |
| fLLM    | 127.0.0.1 | 21904 |

The local fLLM endpoint is `http://127.0.0.1:21904/v1/chat/completions`, using model `local-eliza` by default.

To view gateway configuration options:

```bash
java Gateway.java --help
```

For example, to change the gateway port and fLLM timeout:

```bash
java Gateway.java --port 8081 --timeout 5
```

## API usage

### POST /chat

Send a UTF-8 plain-text query with a user ID. The gateway accepts the project's HTTP/1.1 subset, with the following required headers:

| Header           | Description                                                   |
|------------------|---------------------------------------------------------------|
| `X-User-ID`      | 1–64 ASCII letters, digits, periods, underscores, or hyphens  |
| `Content-Type`   | `text/plain` (parameters such as `charset=utf-8` are allowed) |
| `Content-Length` | Encoded body length in bytes, up to 65,536                    |

The query must not be blank. The gateway handles one request per connection and sends `Connection: close` in its response.

### Example request

```bash
curl --http1.1 -i \
  -X POST \
  -H "X-User-ID: alice" \
  -H "Content-Type: text/plain; charset=utf-8" \
  --data "How are you today?" \
  http://127.0.0.1:8080/chat
```

`curl` calculates the Content-Length header automatically. An approved request with healthy backends returns `200 OK` and the generated plain-text answer.

### Response codes

| Status                   | Meaning                                               |
|--------------------------|-------------------------------------------------------|
| `200 OK`                 | Approved request; fLLM completed successfully         |
| `400 Bad Request`        | Malformed or invalid client request                   |
| `404 Not Found`          | Unsupported request path                              |
| `405 Method Not Allowed` | Unsupported method on `/chat`; includes `Allow: POST` |
| `429 Too Many Requests`  | User exceeded the current window's rate limit         |
| `502 Bad Gateway`        | Backend service or request-processing failure         |

## Suggested verification

These are manual checks to run against the local environment, not a report of completed tests.

- Send a valid request and confirm the status and byte-accurate response framing.
- Send four requests for a fresh DEFAULT-tier user within one fixed window. With healthy backends, expect three HTTP 200 responses and one HTTP 429 response.
- Send concurrent requests for the same fresh user within one fixed window. Verify that the final counter equals the number of attempts and that no more than the tier limit is approved, regardless of completion order.
- Send a malformed request or duplicate header and confirm HTTP 400 without backend calls.
- Send a valid request to an unknown route or use an unsupported method on `/chat` and confirm the corresponding HTTP 404 or 405 response.
- Simulate a backend failure and verify error handling and the no-rollback policy for completed Redis increments.

## Scope and limitations

This is an educational gateway, not a production authentication or API management system. It trusts the supplied user ID, implements a restricted HTTP subset, uses fixed-window metering, and does not retain conversation history. Persistent inbound connections, chunked request bodies, and HTTP pipelining are outside the project scope.

The current source uses fixed local addresses for the Time, WHOIS, and Redis clients. The WHOIS client still needs its required read timeout added; strict boundary validation also warrants further testing. Use the default backend ports for the current implementation.

## Acknowledgments and references

The course supplied the backend services, starter infrastructure, and fLLM adapter. The local ELIZA-style fLLM is distributed as a runnable JAR, not as implementation source.

- [Computer Networks: A Systems Approach](https://7e.systemsapproach.org/) — Peterson and Davie
- [RFC 868: Time Protocol](https://www.rfc-editor.org/rfc/rfc868.html)
- [RFC 3912: WHOIS Protocol](https://www.rfc-editor.org/rfc/rfc3912.html)
- [Redis serialization protocol (RESP)](https://redis.io/docs/latest/develop/reference/protocol-spec/)
- [Redis INCR](https://redis.io/docs/latest/commands/incr/)
- [Java 21 Virtual Threads](https://docs.oracle.com/en/java/javase/21/core/virtual-threads.html)
