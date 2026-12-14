<h1 align="center">data-pipes</h1>

<p align="center">
  <b>Turn a slow, memory-hungry batch job into a set of steps that all run at the same time.</b><br>
  Read once. Process in parallel. Send results to many places. Keep memory use flat.
</p>

<p align="center">
  <img alt="Java 11+" src="https://img.shields.io/badge/Java-11%2B-orange">
  <img alt="Version 1.1.0" src="https://img.shields.io/badge/version-1.1.0-blue">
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

<p align="center"><i>A real pipeline from the <a href="TUTORIAL.md">tutorial</a>. Every box runs at the same time.</i></p>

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
- 🪶 **Tiny.** No framework, no runtime, no config files. Java 11 and SLF4J.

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

<p align="center">
  <b>🚀 <a href="GETTING_STARTED.md">GETTING STARTED</a></b>: install it and run your first pipeline in minutes<br>
  <b>📘 <a href="TUTORIAL.md">TUTORIAL</a></b>: combine, idle, and the order pipeline above built step by step
</p>

---

## How it works

### Workers

| Worker     | What it does                    | Method you write                             | Throws           |
|------------|---------------------------------|----------------------------------------------|------------------|
| **Writer** | Produces data. The start.       | `writeTo(OutputStream[] out)`                | `WriteException` |
| **Joiner** | Takes data in, sends data out.  | `join(InputStream[] in, OutputStream[] out)` | `JoinException`  |
| **Reader** | Consumes data. The end.         | `readFrom(InputStream[] in)`                 | `ReadException`  |

Pass a lambda plus a name, or a class that implements `StreamsWriter`, `StreamsJoiner` or `StreamsReader`.

### Rows

A **row** is `writer → joiners (zero or more) → reader`. Every new `.writer(...)` starts a new row below the previous one. Each worker runs on its own thread.

### Combine: one worker, more than one row

A normal call creates a **new** worker. A `...Combine()` call does **not**. It takes a worker from the **row directly above** and connects it to this row too. It is still one worker: its code runs once, on one thread, with more pipes.

| Call              | Which worker it reuses                                 | What that worker gets              |
|-------------------|--------------------------------------------------------|------------------------------------|
| `writerCombine()` | the writer of the row above                            | 1 more output                      |
| `joinerCombine()` | the worker in the row above **at the same position**   | 1 more input **and** 1 more output |
| `readerCombine()` | the reader that ends the row above (any position)      | 1 more input                       |

```
row 0:  [A] ───> ┌───┐ ───> [X]        J: in[0] from A,  out[0] to X
                 │ J │
row 1:  [B] ───> └───┘ ───> [Y]        J: in[1] from B,  out[1] to Y
```

**Index rule:** new pipes are added at the end of the arrays, so `in[i]` and `out[i]` belong to the worker's i-th row, counted from its top row and starting at 0.

### Idle: an empty placeholder

Every row must start with a writer and end with a reader. When a row has no real source or no real destination, use an idle worker.

An idle worker is a **real worker with empty code**. Each call creates a new one, named `Idle`, with its own thread. Its code returns at once, and then the library closes its pipes. So:

- its **outputs** are empty: the next worker sees "end of data" at once;
- its **inputs** are closed: anything written into them fails with `Pipe closed`, or is silently lost.

| Call           | Inputs              | Outputs | Use it when…                                                       |
|----------------|---------------------|---------|--------------------------------------------------------------------|
| `writerIdle()` | none                | empty   | a row has no source                                                |
| `joinerIdle()` | closed: don't write | empty   | a row has nothing to do at this position (does **not** pass data through) |
| `readerIdle()` | closed: don't write | none    | a row has no destination                                           |

```
row 0:  [source] ───> ┌───────┐ ───> [X]      row 1 exists only to carry
                      │ split │                split's second output,
row 1:  (idle)   ───> └───────┘ ───> [Y]      so it starts with an idle writer
```

### Checking a network

`displayNet()` prints the network before it runs: one line per row, each worker with its kind (`W` writer, `J` joiner, `R` reader) and name. A worker that covers several rows shows, in brackets, the `in[i]` / `out[i]` index it uses for that row:

```
row 0:  W source --> J split[0] --> R X
row 1:  W Idle   --> J split[1] --> R Y
```

See [GETTING_STARTED](GETTING_STARTED.md#4-check-the-wiring-with-displaynet) for how to read it and spot mistakes.

## Good to know

- **Errors.** Throw `WriteException`, `JoinException` or `ReadException` from your workers. The failed worker's pipes are closed so its neighbours stop too, and `doStream()` throws one `DataPipeException` with the first error as the cause and the rest as suppressed. Unchecked exceptions are not collected this way: the next worker sees a normal "end of data". Avoid them.
- **Deadlocks.** Pipes hold 1 KB. If one worker writes a lot to `out[0]` before `out[1]`, and the other side reads `in[1]` before `in[0]`, both wait forever. Keep the orders the same, mix the pipes, or give each pipe its own reader. `closeAllPipedStreams()` can break a stuck network.
- **Your own thread pool.** `doStream(executor)` needs a pool that can run every worker at the same time, idle workers included.
- **The builder checks very little.** If the row above is too short, `joinerCombine()` throws `IndexOutOfBoundsException`. If it has a reader at that position, `joinerCombine()` silently connects to that reader. Always look at `displayNet()`.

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

Build and run them with `mvn test -Dgpg.skip`.

## License

BSD 3-Clause. See [LICENSE](LICENSE).
