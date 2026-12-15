# data-pipes

<p>
  <b>Turn a slow, memory-hungry batch job into a set of steps that all run at the same time.</b><br>
  Read once. Process in parallel. Send results to many places. Keep memory use flat.
</p>

<p>
  <img alt="Java 25+" src="https://img.shields.io/badge/Java-25%2B-orange">
  <img alt="Version 1.2.0" src="https://img.shields.io/badge/version-1.2.0-blue">
  <img alt="Dependencies: SLF4J only" src="https://img.shields.io/badge/dependencies-SLF4J%20only-brightgreen">
  <img alt="License: BSD-3-Clause" src="https://img.shields.io/badge/license-BSD--3--Clause-lightgrey">
</p>

---

```
                       ┌──────────┐            ┌─────┐
   [EU orders.csv] ───>│          │── valid ──>│ tee │──> [gzip] ──> [archive.csv.gz]
                       │ validate │            │     │
   [US orders.csv] ───>│          │            └─────┘──> [totals per country]
                       │          │
                       └──────────┘── rejected ──────────> [rejects.csv]

          8 steps · 8 threads · every file read exactly once · a few KB of buffers
```

<p><i>A real pipeline from the <a href="TUTORIAL.md">tutorial</a>. Every box runs at the same time.</i></p>

---

## The problem

Every team has this job somewhere: **read something big → check it → transform it → write it to a few places.**

The usual way is to do it **one step at a time**:

```
 read the whole file ──> validate it all ──> compress it all ──> write it ──> read it AGAIN for the report
 └─────────────────────────────── total time = sum of every step ───────────────────────────────┘
```

- 💾 **Memory grows with the data.** A 10 GB file means 10 GB in memory, or a pile of temp files.
- 🐢 **Steps wait for each other.** Compression can't start until validation has finished everything.
- 🔁 **The same data is read again and again**, once for each output.
- 🧵 **Doing it concurrently by hand is hard.** Threads, piped streams, closing them in the right order, passing errors between threads, threads that hang forever… it's easy to get wrong.

## The data-pipes way

You describe **the steps** and **how they connect**. data-pipes does the rest.

```
 [read] ──> [validate] ──> [compress] ──> [write]
   ▲            ▲             ▲             ▲
   └────────────┴─────────────┴─────────────┘
        all running at the same time, on their own threads,
        passing small chunks through 1 KB pipes
```

- ⚡ **Steps overlap.** The first line is compressed while the last line is still being read. Total time gets close to the **slowest step**, not the sum of all steps.
- 💾 **Memory stays flat.** Each connection holds 1 KB. 10 MB or 10 GB, it makes no difference.
- 🔀 **Read once, send anywhere.** Split, merge, copy and route data between steps. No second pass.
- 🧩 **Works with everything you already use.** Every step is plain `InputStream` / `OutputStream`: GZIP, encryption, JSON or CSV parsers, file I/O, HTTP or S3 uploads, database blobs.
- 🛡️ **Fails loudly, never hangs.** When one step fails, the steps connected to it are stopped too, and you get **one** exception that holds every error.
- 👀 **See it before you run it.** Print the whole network and check the wiring first.
- 🪶 **Tiny.** No framework, no runtime, no config files. Java 25 and SLF4J.

## Before and after

|                               | Step by step              | Threads by hand                  | **data-pipes**                     |
|-------------------------------|---------------------------|----------------------------------|------------------------------------|
| Memory for a 10 GB input      | up to 10 GB or temp files | small, if you get it right       | **small, always (1 KB per pipe)**  |
| Total time                    | sum of all steps          | close to the slowest step        | **close to the slowest step**      |
| One input to many outputs     | read it many times        | your own fan-out code            | **built in**                       |
| Many inputs to one output     | concatenate first         | your own merge code              | **built in**                       |
| Thread and pipe handling      | none needed               | yours to write and debug         | **handled for you**                |
| A failure in one step         | easy                      | hung threads, lost errors        | **all steps stop, one exception**  |
| Can you see the wiring?       | it's in the code          | it's spread across the code      | **`displayNet()` prints it**       |

---

## What you can build

### 🔗 Chains: transform while you transfer

```
 [DB export] ──> [to JSON] ──> [gzip] ──> [encrypt] ──> [upload]
```

Upload starts while the export is still running. No temp files, no waiting.

### 🔀 Split: route data to where it belongs

```
                ┌────────┐ ──> [errors.log]
 [app.log] ───> │ router │
                └────────┘ ──> [everything-else.log]
```

Separate errors from noise, good records from bad ones, or one customer's data from another's, all in one pass.

### 🪢 Merge: many sources, one stream

```
 [eu-orders.csv] ───> ┌───────┐
                      │ merge │ ───> [all-orders.csv]
 [us-orders.csv] ───> └───────┘
```

Combine regional exports, shards or log files into a single stream, as they are being read.

### 📣 Copy: read once, use many times

```
                           ┌───> [gzip] ──> [archive]
 [orders] ───> [tee] ──────┼───> [daily report]
                           └───> [checksum]
```

Archive, report and verify from **one** read of the source.

### 🌳 Trees: merge in levels

```
 [shard 1] ───> ┌────────┐
                │ merge  │ ───> ┌───────────┐
 [shard 2] ───> └────────┘      │           │
                                │ merge all │ ───> [result]
 [shard 3] ───> ┌────────┐      │           │
                │ merge  │ ───> └───────────┘
 [shard 4] ───> └────────┘
```

Build multi-level networks: pairwise merges feeding a final merge, all running at once.

### 🛤️ Lanes: many jobs side by side

```
 [file A] ──> [parse] ──> [store]
 [file B] ──> [parse] ──> [store]
 [file C] ──> [parse] ──> [store]
```

Independent pipelines in one call, all running in parallel, with one place to collect errors.

**Real uses:** nightly ETL · log processing · splitting and merging large CSV/JSON exports · backup and archive jobs · compressing, encrypting or hashing on the fly · streaming uploads to S3 or HTTP · data migrations between systems.

---

<p>
  <b>🚀 <a href="GETTING_STARTED.md">GETTING STARTED</a></b>: install it and run your first pipeline in minutes<br>
  <b>📘 <a href="TUTORIAL.md">TUTORIAL</a></b>: <code>...Above()</code>, <code>no...()</code>, and the order pipeline above built step by step
</p>

---

## How it works

### Workers

| Worker     | What it does                                                         | Method you write                             | Throws           |
|------------|----------------------------------------------------------------------|----------------------------------------------|------------------|
| **Writer** | Puts data into the network. The start.                               | `writeTo(OutputStream[] out)`                | `WriteException` |
| **Joiner** | Joins the pipe before it to the pipe after it; works on the data.    | `join(InputStream[] in, OutputStream[] out)` | `JoinException`  |
| **Reader** | Takes data out of the network. The end.                              | `readFrom(InputStream[] in)`                 | `ReadException`  |

Pass a lambda plus a name, or a class that implements `StreamsWriter`, `StreamsJoiner` or `StreamsReader`. Every term (worker, pipe, row, position, box, ...) is explained with a small example in [Key terms](TUTORIAL.md#key-terms).

### Rows

A **row** is `writer → joiners (zero or more) → reader`. Every new `.writer(...)` starts a new row below the previous one. Each worker runs on its own thread.

### Above: one worker, more than one row

A normal call creates a **new** worker. A `...Above()` call does **not**. It takes the worker from the **row directly above** and connects it to this row too. It is still one worker: its code runs once, on one thread, with more pipes.

| Call            | Which worker it reuses                                 | What that worker gets              |
|-----------------|--------------------------------------------------------|------------------------------------|
| `writerAbove()` | the writer of the row above                            | 1 more output                      |
| `joinerAbove()` | the joiner in the row above **at the same position**   | 1 more input **and** 1 more output |
| `readerAbove()` | the reader that ends the row above (any position)      | 1 more input                       |

```
row 0:  [A] ───> ┌───┐ ───> [X]        J: in[0] from A,  out[0] to X
                 │ J │
row 1:  [B] ───> └───┘ ───> [Y]        J: in[1] from B,  out[1] to Y
```

**Index rule:** new pipes are added at the end of the arrays, so `in[i]` and `out[i]` belong to the worker's i-th row, counted from its top row and starting at 0.

Each `...Above()` call is checked while you build. If there is no worker of the right kind above, it throws a `DataPipeException` that says what it found, for example:

```
row 1, position 2: joinerAbove() found reader "R" above, expected a joiner
```

### No: an empty place

Every row starts with a writer and ends with a reader. When a row has no source, no destination, or nothing to do at some position, leave that place empty with `noWriter()`, `noJoiner()` or `noReader()`.

An empty place is **not a worker**: nothing runs there and it takes no thread. The neighbouring worker still gets a stream for that row, and that stream does nothing:

| Call         | The worker before it…          | The worker after it…                     | Use it when…               |
|--------------|--------------------------------|------------------------------------------|----------------------------|
| `noWriter()` | (none)                         | reads an empty stream ("end of data" at once) | a row has no source   |
| `noJoiner()` | writes into nowhere: bytes are dropped | reads an empty stream            | a row has nothing to do at this position (it does **not** pass data through) |
| `noReader()` | writes into nowhere: bytes are dropped | (none)                           | a row has no destination   |

```
row 0:  [source] ───> ┌───────┐ ───> [X]      row 1 exists only to carry
                      │ split │                split's second output,
row 1:  (none)   ───> └───────┘ ───> [Y]      so it has no writer
```

### Checking a network

`displayNet()` prints the network before it runs: one line per row, each worker with its kind (`W` writer, `J` joiner, `R` reader) and name. An empty place shows as `(none)`. A worker that covers several rows is drawn **once**, as a box across those rows; its top row uses `in[0]` / `out[0]`, the next row `in[1]` / `out[1]`:

```
row 0:  W eu-orders --> +------------+ --> +-------+ --> J gzip    --> R archive
                        |            |     | J tee |
row 1:  W us-orders --> | J validate | --> +-------+ --> R summary
                        |            |
row 2:  W (none)    --> +------------+ --> R rejects
```

See [GETTING_STARTED](GETTING_STARTED.md#4-check-the-wiring-with-displaynet) for how to read it and spot mistakes.

## Good to know

- **Errors.** Throw `WriteException`, `JoinException` or `ReadException` from your workers. The failed worker's pipes are closed so its neighbours stop too, and `doStream()` throws one `DataPipeException` with the first error as the cause and the rest as suppressed. Unchecked exceptions are not collected this way: the next worker sees a normal "end of data". Avoid them.
- **Deadlocks.** Pipes hold 1 KB. If one worker writes a lot to `out[0]` before `out[1]`, and the other side reads `in[1]` before `in[0]`, both wait forever. Keep the orders the same, mix the pipes, or give each pipe its own reader. `closeAllPipedStreams()` can break a stuck network.
- **Your own thread pool.** `doStream(executor)` needs a pool that can run every worker at the same time. Empty places (`no...()`) don't count.
- **Upgrading from 1.1.0.** `...Combine()` was renamed to `...Above()`, and `...Idle()` to `no...()`. The old names are gone, so rename the calls when you upgrade.

## Examples in this repository

| Test                    | Network                                                          |
|-------------------------|------------------------------------------------------------------|
| `OrderPipelineTest`     | the EU/US order pipeline shown at the top                        |
| `SinglePipeTest`        | writer → joiner → reader                                         |
| `MultiParallelPipeTest` | three separate rows                                              |
| `_1_2M_2_Test`          | one source split to two readers                                  |
| `_2_2M_1_Test`          | two sources merged into one reader                               |
| `_2_2M_2_Test`          | two sources, joiner swaps bytes between rows                     |
| `_2_2M_2M_2_Test`       | two swapping joiners one after the other                         |
| `_4W_2M_1M_4R_Test`     | 4 writers → merged in pairs → merged all together → 4 readers    |
| `DeadLockTest`          | (disabled) shows a deadlock and `closeAllPipedStreams()`         |

Build and run them with `mvn test` (JDK 25).

## License

BSD 3-Clause. See [LICENSE](LICENSE).
