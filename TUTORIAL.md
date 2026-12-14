# data-pipes Tutorial

This tutorial has three parts:

- **Part 1: Basics.** What the library does, and your first pipe.
- **Part 2: Combine and Idle.** The two ideas that let rows talk to each other, shown with small examples.
- **Part 3: A real project.** We build an order-processing pipeline step by step. Most of the tutorial is here.

All code runs on Java 11+.

---

## How to read the diagrams

Every network in this tutorial has a diagram. They all use the same symbols:

```
[name]       a worker
(idle)       an idle worker: a placeholder that does nothing
───>         a pipe: bytes flow left to right

┌──────┐
│ name │     one worker that covers several rows
└──────┘
```

---

# Part 1: Basics

## 1. What is this library for?

Say you have a big file and you want to process it in steps: read it, check it, compress it, save it. You could load it all into memory and run each step one after another. With a 10 GB file, that is slow and uses a lot of memory.

data-pipes runs **all the steps at the same time**, each on its own thread. Data flows between steps through small pipes, and each pipe holds only 1 KB. Step 3 starts working on the first lines while step 1 is still reading the rest of the file. Memory use stays small however big the data is.

You describe the steps and how they connect. The library creates the threads and the pipes, runs everything, waits for the end and reports any errors.

## 2. The three kinds of worker

Each step is a **worker**. There are three kinds:

| Worker     | What it does                    | You write                                    |
|------------|---------------------------------|----------------------------------------------|
| **Writer** | Produces data. The start.       | `writeTo(OutputStream[] out)`                |
| **Joiner** | Takes data in, sends data out.  | `join(InputStream[] in, OutputStream[] out)` |
| **Reader** | Consumes data. The end.         | `readFrom(InputStream[] in)`                 |

A worker only sees plain Java `InputStream`s and `OutputStream`s. You can read and write them any way you like: text, CSV, JSON, gzip and so on.

They are arrays because one worker can be connected to more than one pipe. Part 2 shows how that happens.

## 3. Your first pipe

```
[hello] ───> [copy] ───> [print]
```

```java
import org.frozenarc.datapipes.DataPipes;
import org.frozenarc.datapipes.joiner.JoinException;
import org.frozenarc.datapipes.joiner.StreamsJoinerFI;
import org.frozenarc.datapipes.reader.ReadException;
import org.frozenarc.datapipes.reader.StreamsReaderFI;
import org.frozenarc.datapipes.writer.StreamsWriterFI;
import org.frozenarc.datapipes.writer.WriteException;

import java.io.IOException;

public class HelloPipe {

    public static void main(String[] args) throws Exception {

        StreamsWriterFI hello = out -> {
            try {
                out[0].write("hello".getBytes());
            } catch (IOException e) {
                throw new WriteException(e);
            }
        };

        StreamsJoinerFI copy = (in, out) -> {
            try {
                in[0].transferTo(out[0]);
            } catch (IOException e) {
                throw new JoinException(e);
            }
        };

        StreamsReaderFI print = in -> {
            try {
                in[0].transferTo(System.out);
                System.out.println();
            } catch (IOException e) {
                throw new ReadException(e);
            }
        };

        DataPipes.init()
                 .writer("hello", hello).joiner("copy", copy).reader("print", print)
                 .done()
                 .displayNet()
                 .doStream();
    }
}
```

What happens:

- `init()` starts a new network.
- `.writer(...).joiner(...).reader(...)` is one **row**. A row always starts with a writer and ends with a reader. It can have any number of joiners in between, including none.
- `done()` ends the building.
- `displayNet()` prints the network so you can check it.
- `doStream()` runs it and waits until every worker has finished.

You don't close any streams yourself. When a worker returns, the library closes its streams. That is how the next worker learns that the data has ended.

## 4. Checking your network with `displayNet()`

The example above prints:

```
row 0:  W hello --> J copy --> R print
```

Each line is one row. Each worker is shown with a letter for its kind (`W` writer, `J` joiner, `R` reader) and its name. Once you use combines in Part 2, you'll also see numbers in brackets. Those are explained in [section 7](#7-combine-one-worker-more-than-one-row).

Always look at this output before you run a new network. If it doesn't match your drawing, the network is not wired the way you think. [GETTING_STARTED](GETTING_STARTED.md#4-check-the-wiring-with-displaynet) has more on reading it.

## 5. Writing workers as classes

Lambdas are short. When a worker needs settings, a small class can be clearer:

```java
import org.frozenarc.datapipes.joiner.JoinException;
import org.frozenarc.datapipes.joiner.StreamsJoiner;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class PrefixJoiner implements StreamsJoiner {

    private final byte[] prefix;

    PrefixJoiner(String prefix) {
        this.prefix = prefix.getBytes();
    }

    @Override
    public void join(InputStream[] in, OutputStream[] out) throws JoinException {
        try {
            out[0].write(prefix);
            in[0].transferTo(out[0]);
        } catch (IOException e) {
            throw new JoinException(e);
        }
    }

    @Override
    public String name() {
        return "prefix";
    }
}
```

```java
DataPipes.init()
         .writer("hello", hello).joiner(new PrefixJoiner(">> ")).reader("print", print)
         .done()
         .doStream();
```

---

# Part 2: Combine and Idle

## 6. Many rows

Calling `.writer(...)` again after a `.reader(...)` starts a new row below the previous one.

```
row 0:  [hello]   ───> [copy] ───> [print]
row 1:  [bonjour] ───> [copy] ───> [print]
row 2:  [tag]     ───> [copy] ───> [print]
```

```java
static StreamsWriterFI text(String s) {
    return out -> {
        try {
            out[0].write(s.getBytes());
        } catch (IOException e) {
            throw new WriteException(e);
        }
    };
}

DataPipes.init()
         .writer("hello",   text("hello"))  .joiner("copy", copy).reader("print", print)
         .writer("bonjour", text("bonjour")).joiner("copy", copy).reader("print", print)
         .writer("tag",     text("tag"))    .joiner("copy", copy).reader("print", print)
         .done()
         .doStream();
```

That gives 9 workers and 9 threads. The rows don't know about each other; they just run at the same time.

Rows that never touch each other aren't very interesting. **Combine** is how rows share data.

## 7. Combine: one worker, more than one row

### The short version

> **A normal call creates a new worker.**
> **A `...Combine()` call does not create a new worker. It takes a worker from the row directly above and connects it to this row too.**

That worker is still **one** worker. It runs **once**, on **one** thread, but now it has more pipes.

```java
.writer("A", a).joiner("J", j)  .reader("X", x)   // row 0: creates J
.writer("B", b).joinerCombine() .reader("Y", y)   // row 1: J again, not a new joiner
```

```
row 0:  [A] ───> ┌───┐ ───> [X]
                 │ J │
row 1:  [B] ───> └───┘ ───> [Y]
```

### What exactly happens

First, compare with a **normal** call. When you write `.joiner("J", j)`, the library:

1. creates a **new** worker `J` (one more thread);
2. connects the pipe coming from the previous worker in this row to `J` as an input;
3. creates a **new pipe** for `J`'s output, which goes to the next worker in this row.

A **combine** call does the same steps 2 and 3, but **skips step 1**. Instead of creating a new worker, it picks one that already exists in the row above. Each kind of combine picks a different worker and adds different pipes:

| Call              | Which worker it picks                                                       | What it adds to that worker                                                 |
|-------------------|-----------------------------------------------------------------------------|-----------------------------------------------------------------------------|
| `writerCombine()` | the **writer** of the row above                                             | **1 output**: a new pipe that starts this row                               |
| `joinerCombine()` | the worker in the row above **at the same position** (same column)          | **1 input** (from the previous worker in this row) **and 1 output** (to the next worker in this row) |
| `readerCombine()` | the **reader** that ends the row above (it does not need the same position) | **1 input** (from the previous worker in this row)                          |

New pipes are always added **at the end** of the worker's `in[]` / `out[]` arrays. That gives us:

> **The index rule:** for a worker that covers several rows, `in[i]` and `out[i]` belong to its i-th row, counted from its top row and starting at 0.

`displayNet()` prints that index for you, in brackets after the worker's name:

```
row 0:  W A --> J J[0] --> R X        <- J uses in[0] and out[0] for this row
row 1:  W B --> J J[1] --> R Y        <- J uses in[1] and out[1] for this row
```

### Before and after, step by step

Building the example above one call at a time:

| After this call            | `J` has                                               |
|----------------------------|-------------------------------------------------------|
| `.joiner("J", j)` (row 0)  | `in[0]` from A, `out[0]` to X                         |
| `.joinerCombine()` (row 1) | `in[0]` from A, **`in[1]` from B**, `out[0]` to X, **`out[1]` to Y** |

When the network runs, `J`'s code is called **once** with both arrays:

```java
StreamsJoinerFI j = (in, out) -> {
    // in.length  == 2   -> in[0] is row 0 (from A), in[1] is row 1 (from B)
    // out.length == 2   -> out[0] is row 0 (to X),  out[1] is row 1 (to Y)
};
```

Your code decides what to do with them: copy, merge, split, swap, ignore. The library only does the wiring.

### The three combines in pictures

**`writerCombine()`**: one writer sends data into several rows.

```java
.writer("W", w).reader("X", x)
.writerCombine().reader("Y", y)        // W gets out[1]
```

```
row 0:  ┌───┐ ───> [X]          W writes out[0] for X
        │ W │                   and out[1] for Y
row 1:  └───┘ ───> [Y]
```

**`joinerCombine()`**: one joiner sits across several rows. It always gets an input **and** an output for the new row, so a combined joiner always has as many inputs as outputs.

**`readerCombine()`**: one reader takes data from several rows.

```java
.writer("A", a).reader("R", r)
.writer("B", b).readerCombine()        // R gets in[1]
```

```
row 0:  [A] ───> ┌───┐          R reads in[0] from A
                 │ R │          and in[1] from B
row 1:  [B] ───> └───┘
```

### Covering more rows

Each combine adds **one** row. To cover 3 rows, combine twice; to cover 4 rows, combine three times:

```java
.writer("A", a).joiner("J", j)  .reader("X", x)
.writer("B", b).joinerCombine() .reader("Y", y)    // J: 2 inputs, 2 outputs
.writer("C", c).joinerCombine() .reader("Z", z)    // J: 3 inputs, 3 outputs
```

```
row 0:  [A] ───> ┌───┐ ───> [X]
                 │   │
row 1:  [B] ───> │ J │ ───> [Y]
                 │   │
row 2:  [C] ───> └───┘ ───> [Z]
```

### Mistakes the builder does not catch

A combine always looks at the row **directly above**. Rows that share a worker must be next to each other. The builder checks very little else, so watch out for these:

- **The row above is too short.** If there is no worker at that position in the row above, `joinerCombine()` fails with a plain `IndexOutOfBoundsException` while you build.
- **The row above has a reader at that position.** `joinerCombine()` then connects to that **reader** instead of a joiner. There is **no error**. The reader gets an extra input, the new row's output pipe is never written, and the row's own reader receives nothing. You can spot it in `displayNet()`: a reader (`R`) in the middle of a row.

  ```
  row 0:  W A --> R R[0]
  row 1:  W B --> R R[1] --> R Y        <- R is a reader, but it sits where a joiner should be
  ```

Always run `displayNet()` after adding combines and check that every `J` is where you expect it.

## 8. Idle: an empty placeholder

### The short version

Every row must start with a writer and end with a reader. Sometimes a row has **no real source** or **no real destination**. You then put an **idle** worker there as a placeholder.

### What exactly an idle worker is

An idle worker is a **real worker whose code is empty**. Each idle call:

1. creates a **new** worker named `Idle`, with its own thread. It shows up in `displayNet()` as `Idle`;
2. connects its pipes exactly like a normal worker would.

When the network runs, the idle worker's code returns at once, without reading or writing anything. The library then does what it does for **every** worker that finishes: it **closes all of that worker's pipes**. That closing is the only thing an idle worker really does, and it has two effects:

- **On its output pipes:** the next worker sees **"end of data"** at once. Its first `read()` returns `-1`, and `transferTo()` copies nothing.
- **On its input pipes:** the pipe is closed on the reading side. Whoever writes into it gets **`IOException: Pipe closed`**. If the write happens to land just before the close, the bytes are **silently thrown away** instead. Either way, the data is lost.

Every idle call creates a **separate** idle worker. They are not shared, and two `writerIdle()` calls make two idle writers.

### The three idle workers

| Call           | Inputs                        | Outputs                          | Use it when…                                                       |
|----------------|-------------------------------|----------------------------------|--------------------------------------------------------------------|
| `writerIdle()` | none                          | **empty**: next worker sees end of data at once | a row has **no source**, because its data comes from a combined worker later in the row |
| `joinerIdle()` | **closed**: never write to it | **empty**: next worker sees end of data at once | a row has **nothing to do at this position**, but needs to reach a combine further right |
| `readerIdle()` | **closed**: never write to it | none                             | a row has **no destination**, because its data was already taken by a combined worker earlier in the row |

So:

- `writerIdle()` = **an empty source**.
- `readerIdle()` = **a closed drain**. Nothing may be sent into it.
- `joinerIdle()` = **both**: a closed drain on the left and an empty source on the right. It **does not pass data through**.

### Why a row with nothing in it?

Because **a combined worker only gets an extra pipe if there is a row for that pipe**. Pipes always live in rows.

A joiner that splits one stream into two needs a second output, so it needs a second row. That row has no source of its own, so it starts with `writerIdle()`:

```
row 0:  [source] ───> ┌───────┐ ───> [X]
                      │ split │
row 1:  (idle)   ───> └───────┘ ───> [Y]
```

`split` gets `in[1]` from the idle writer. It is empty, so `split` simply ignores it.

A joiner that merges two streams into one has a second output it does not need. That row has no destination, so it ends with `readerIdle()`:

```
row 0:  [A] ───> ┌───────┐ ───> [X]
                 │ merge │
row 1:  [B] ───> └───────┘ ───> (idle)
```

`merge` must **never** write to `out[1]`, because that pipe goes to the idle reader.

### Example: `joinerIdle()`

Here `split` is at position 2. Row 1 has no source and nothing to do at position 1, but it must reach position 2 to combine with `split`. `writerIdle()` and `joinerIdle()` fill the gap:

```
row 0:  [A]    ───> [J1]   ───> ┌───────┐ ───> [X]
                                │ split │
row 1:  (idle) ───> (idle) ───> └───────┘ ───> [Y]
```

```java
DataPipes.init()
         .writer("A", a).joiner("J1", j1).joiner("split", split).reader("X", x)
         .writerIdle()  .joinerIdle()    .joinerCombine()       .reader("Y", y)
         .done()
         .displayNet()
         .doStream();
```

```
row 0:  W A    --> J J1   --> J split[0] --> R X
row 1:  W Idle --> J Idle --> J split[1] --> R Y
```

`split` gets `in[1]` from the idle joiner. It is empty: the first `read()` returns `-1`.

**Don't** use `joinerIdle()` to pass data through. In a row like `[B] ───> (idle) ───> ...`, B's data goes into a closed pipe and is lost. To pass data through unchanged, use a real joiner that copies `in[0]` to `out[0]`.

### Idle workers cost a thread

Idle workers are real workers, so each one uses a thread from the pool. This matters when you pass your own thread pool to `doStream(executor)`: count the idle workers too.

## 9. Split: one source, two destinations

A joiner reads one stream and sends every byte to two readers.

```
row 0:  [hello] ───> ┌─────┐ ───> [print]
                     │ dup │
row 1:  (idle)  ───> └─────┘ ───> [print]
```

```java
StreamsJoinerFI dup = (in, out) -> {
    try {
        int b;
        while ((b = in[0].read()) != -1) {
            out[0].write(b);
            out[1].write(b);
        }
    } catch (IOException e) {
        throw new JoinException(e);
    }
};

DataPipes.init()
         .writer("hello", text("hello")).joiner("dup", dup).reader("print", print)
         .writerIdle()                  .joinerCombine()  .reader("print", print)
         .done()
         .displayNet()
         .doStream();
```

```
row 0:  W hello --> J dup[0] --> R print
row 1:  W Idle  --> J dup[1] --> R print
```

- Row 1 has no real source, so it starts with `writerIdle()`.
- `joinerCombine()` makes `dup` cover row 1 as well, which gives `dup` a second output, `out[1]`.
- `dup` also gets a second input, `in[1]`, from the idle writer. It is empty, so `dup` ignores it.

It prints `hello` twice.

## 10. Merge: two sources, one destination

The opposite of a split. Two writers, and a joiner that mixes their bytes into one output.

```
row 0:  [hello] ───> ┌─────┐ ───> [print]
                     │ zip │
row 1:  [hello] ───> └─────┘ ───> (idle)
```

```java
StreamsJoinerFI zip = (in, out) -> {
    try {
        int a, b;
        do {
            a = in[0].read();
            b = in[1].read();
            if (a != -1) out[0].write(a);
            if (b != -1) out[0].write(b);
        } while (a != -1 || b != -1);
    } catch (IOException e) {
        throw new JoinException(e);
    }
};

DataPipes.init()
         .writer("hello", text("hello")).joiner("zip", zip).reader("print", print)
         .writer("hello", text("hello")).joinerCombine()  .readerIdle()
         .done()
         .doStream();
```

Prints `hheelllloo`.

Row 1 has no real destination, so it ends with `readerIdle()`. `zip` must never write to `out[1]`, because that pipe goes to the idle reader.

## 11. Swap: data moves between rows

A combined joiner can send each byte to whichever row it wants. This one sends bytes alternately to the top and bottom outputs:

```
row 0:  ["AFCH"] ───> ┌──────┐ ───> [r1]    prints ABCD
                      │ swap │
row 1:  ["EBGD"] ───> └──────┘ ───> [r2]    prints EFGH
```

```java
StreamsJoinerFI swap = (in, out) -> {
    try {
        int a, b;
        boolean straight = true;
        do {
            a = in[0].read();
            b = in[1].read();
            if (a != -1) out[straight ? 0 : 1].write(a);
            if (b != -1) out[straight ? 1 : 0].write(b);
            straight = !straight;
        } while (a != -1 || b != -1);
    } catch (IOException e) {
        throw new JoinException(e);
    }
};

DataPipes.init()
         .writer("w1", text("AFCH")).joiner("swap", swap).reader("r1", print)
         .writer("w2", text("EBGD")).joinerCombine()    .reader("r2", print)
         .done()
         .doStream();
```

## 12. Combines in more than one position

Each position decides on its own whether to start a new worker or combine with the one above. This lets you build trees. Here, four writers are merged in pairs, and then all together:

```
row 0:  [ABCD] ───> ┌────┐ ───> ┌─────┐ ───> [r]
                    │ m1 │      │     │
row 1:  [EFGH] ───> └────┘ ───> │     │ ───> [r]
                                │ ALL │
row 2:  [IJKL] ───> ┌────┐ ───> │     │ ───> [r]
                    │ m2 │      │     │
row 3:  [MNOP] ───> └────┘ ───> └─────┘ ───> [r]
```

```java
// in[0] then in[1], into out[0]
StreamsJoinerFI concatPair = (in, out) -> {
    try {
        in[0].transferTo(out[0]);
        in[1].transferTo(out[0]);
    } catch (IOException e) {
        throw new JoinException(e);
    }
};

// ALL covers 4 rows:
//   in[0] = m1's out[0]   (has ABCDEFGH)
//   in[1] = m1's out[1]   (empty)
//   in[2] = m2's out[0]   (has IJKLMNOP)
//   in[3] = m2's out[1]   (empty)
StreamsJoinerFI concatAll = (in, out) -> {
    try {
        in[0].transferTo(out[0]);
        in[2].transferTo(out[0]);
    } catch (IOException e) {
        throw new JoinException(e);
    }
};

DataPipes.init()
         .writer("ABCD", text("ABCD")).joiner("m1", concatPair).joiner("ALL", concatAll).reader("r", print)
         .writer("EFGH", text("EFGH")).joinerCombine()         .joinerCombine()          .reader("r", print)
         .writer("IJKL", text("IJKL")).joiner("m2", concatPair).joinerCombine()          .reader("r", print)
         .writer("MNOP", text("MNOP")).joinerCombine()         .joinerCombine()          .reader("r", print)
         .done()
         .displayNet()
         .doStream();
```

```
row 0:  W ABCD --> J m1[0] --> J ALL[0] --> R r
row 1:  W EFGH --> J m1[1] --> J ALL[1] --> R r
row 2:  W IJKL --> J m2[0] --> J ALL[2] --> R r
row 3:  W MNOP --> J m2[1] --> J ALL[3] --> R r
```

Look at row 2. In position 1 it calls `joiner(...)`, which starts a **new** joiner `m2`. In position 2 it calls `joinerCombine()`, which **continues** `ALL`.

The first reader prints `ABCDEFGHIJKLMNOP`. The other three get nothing.

> **Tip:** the `...Idle` and `...Combine` methods also accept a `String` that is ignored. You can use it as padding so the rows line up under each other in your code, for example `.joinerCombine("------")`.

---

# Part 3: A real project, the order pipeline

## 13. The story

An online shop gets two order exports every night, one from Europe and one from the US. Each line is one order:

```
orderId,country,amount
```

`orders-eu.csv`

```
1001,DE,49.90
1002,FR,120.00
1003,DE,abc
1004,IT,15.50
```

`orders-us.csv`

```
2001,US,99.99
2002,US,-5.00
2003,CA,42.00
2004,,10.00
```

Some lines are broken: `abc` is not a number, `-5.00` is negative, and `2004` has no country.

Every night we must:

1. **Check** every order. Good orders continue; bad orders go to a **rejects file** so someone can fix them.
2. **Archive** the good orders as a **gzip file**.
3. Print a **summary**: the total amount per country.

In real life these files can be several gigabytes. We don't want to load them into memory, and we don't want to read them more than once. That is a good fit for data-pipes.

We'll build the pipeline in four steps. Each step adds one thing.

## 14. The workers

First, all the workers we'll need. They are small, and each does one job. All the steps below use these same workers. Only the wiring changes.

```java
import org.frozenarc.datapipes.DataPipeException;
import org.frozenarc.datapipes.DataPipes;
import org.frozenarc.datapipes.joiner.JoinException;
import org.frozenarc.datapipes.joiner.StreamsJoinerFI;
import org.frozenarc.datapipes.reader.ReadException;
import org.frozenarc.datapipes.reader.StreamsReaderFI;
import org.frozenarc.datapipes.writer.StreamsWriterFI;
import org.frozenarc.datapipes.writer.WriteException;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class OrderPipeline {

    // ---------- small helpers ----------

    static BufferedReader lines(InputStream in) {
        return new BufferedReader(new InputStreamReader(in, UTF_8));
    }

    static BufferedWriter text(OutputStream out) {
        return new BufferedWriter(new OutputStreamWriter(out, UTF_8));
    }

    static void writeLine(BufferedWriter w, String line) throws IOException {
        w.write(line);
        w.newLine();
    }

    // A line is valid when it looks like: orderId,COUNTRY,amount  (amount > 0)
    static boolean isValid(String line) {
        String[] f = line.split(",", -1);
        if (f.length != 3 || f[0].isBlank() || !f[1].matches("[A-Z]{2}")) {
            return false;
        }
        try {
            return new BigDecimal(f[2]).signum() > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // ---------- writers ----------

    // Streams a file into the pipe.
    static StreamsWriterFI fileSource(Path file) {
        return out -> {
            try (InputStream in = Files.newInputStream(file)) {
                in.transferTo(out[0]);
            } catch (IOException e) {
                throw new WriteException(e);
            }
        };
    }

    // ---------- joiners ----------

    // Reads every input, one after another (idle inputs are simply empty).
    // Good lines  -> out[0]
    // Bad lines   -> the last output
    static final StreamsJoinerFI VALIDATE = (in, out) -> {
        try (BufferedWriter valid = text(out[0]);
             BufferedWriter rejects = text(out[out.length - 1])) {
            for (InputStream input : in) {
                BufferedReader r = lines(input);
                String line;
                while ((line = r.readLine()) != null) {
                    writeLine(isValid(line) ? valid : rejects, line);
                }
            }
        } catch (IOException e) {
            throw new JoinException(e);
        }
    };

    // Copies every line of in[0] to both out[0] and out[1].
    static final StreamsJoinerFI TEE = (in, out) -> {
        try (BufferedReader r = lines(in[0]);
             BufferedWriter first = text(out[0]);
             BufferedWriter second = text(out[1])) {
            String line;
            while ((line = r.readLine()) != null) {
                writeLine(first, line);
                writeLine(second, line);
            }
        } catch (IOException e) {
            throw new JoinException(e);
        }
    };

    // Compresses in[0] into out[0].
    static final StreamsJoinerFI GZIP = (in, out) -> {
        try (GZIPOutputStream gz = new GZIPOutputStream(out[0])) {
            in[0].transferTo(gz);
        } catch (IOException e) {
            throw new JoinException(e);
        }
    };

    // ---------- readers ----------

    // Saves the pipe into a file.
    static StreamsReaderFI fileSink(Path file) {
        return in -> {
            try (OutputStream out = Files.newOutputStream(file)) {
                in[0].transferTo(out);
            } catch (IOException e) {
                throw new ReadException(e);
            }
        };
    }

    // Adds up the amount per country and prints the totals.
    static final StreamsReaderFI SUMMARY = in -> {
        try (BufferedReader r = lines(in[0])) {
            Map<String, BigDecimal> totals = new TreeMap<>();
            String line;
            while ((line = r.readLine()) != null) {
                String[] f = line.split(",");
                totals.merge(f[1], new BigDecimal(f[2]), BigDecimal::add);
            }
            totals.forEach((country, total) -> System.out.println(country + "  " + total));
        } catch (IOException e) {
            throw new ReadException(e);
        }
    };

    // main(...) comes in the steps below
}
```

Two things worth noticing:

- `VALIDATE` reads **all** of its inputs, one after another, and sends bad lines to its **last** output. Written this way, the same code works whether it covers 2 rows or 3, and whether an input is a real file or an idle placeholder. An idle input is just empty.
- Every worker catches `IOException` and throws the library's exception for its kind (`WriteException`, `JoinException`, `ReadException`). That is how errors reach you. See [section 20](#20-when-something-goes-wrong).

## 15. Step 1: archive the orders

Start simple: read the EU file, gzip it, save it.

```
row 0:  [orders] ───> [gzip] ───> [archive]
```

```java
public static void main(String[] args) throws DataPipeException {
    Path dir = Path.of(args.length > 0 ? args[0] : ".");

    DataPipes.init()
             .writer("orders", fileSource(dir.resolve("orders-eu.csv")))
                 .joiner("gzip", GZIP)
                 .reader("archive", fileSink(dir.resolve("orders-valid.csv.gz")))
             .done()
             .displayNet()
             .doStream();
}
```

```
row 0:  W orders --> J gzip --> R archive
```

Three threads work together. Reading, compressing and writing all happen at the same time.

## 16. Step 2: separate the bad orders

Now we put `validate` before `gzip`. `validate` has **two** outputs: good lines go to the archive and bad lines go to the rejects file.

A second output needs a second row. That row has no source of its own; its data comes from `validate`. So:

- start row 1 with `writerIdle()`, a placeholder writer;
- use `joinerCombine()` so that `validate` also covers row 1;
- end row 1 with the rejects file.

```
row 0:  [orders] ───> ┌──────────┐ ───> [gzip] ───> [archive]
                      │ validate │
row 1:  (idle)   ───> └──────────┘ ───> [rejects]
```

```java
DataPipes.init()
         .writer("orders", fileSource(dir.resolve("orders-eu.csv")))
             .joiner("validate", VALIDATE)
             .joiner("gzip", GZIP)
             .reader("archive", fileSink(dir.resolve("orders-valid.csv.gz")))
         .writerIdle()
             .joinerCombine()                 // validate also covers row 1
             .reader("rejects", fileSink(dir.resolve("orders-rejected.csv")))
         .done()
         .displayNet()
         .doStream();
```

```
row 0:  W orders --> J validate[0] --> J gzip    --> R archive
row 1:  W Idle   --> J validate[1] --> R rejects
```

`validate` now has 2 inputs and 2 outputs:

| Stream   | Row | What it is                     |
|----------|-----|--------------------------------|
| `in[0]`  | 0   | the EU orders                  |
| `in[1]`  | 1   | the idle writer (empty)        |
| `out[0]` | 0   | good lines, to `gzip`          |
| `out[1]` | 1   | bad lines, to `rejects`        |

`out[1]` is the **last** output, so `VALIDATE` sends bad lines there, as planned.

Notice that row 1 is shorter than row 0. That's fine: rows don't need to be the same length.

## 17. Step 3: add the summary

The good lines must now go to **two** places: the archive and the summary. We add `tee` after `validate`. It copies every line to two outputs.

`tee` needs a second row for its second output. Row 1 is right below, so `tee` combines into row 1, and row 1 now ends with the summary.

The rejects then need their own row, so they move to a new row 2. `validate` combines into row 2 as well.

```
row 0:  [orders] ───> ┌──────────┐ ───> ┌─────┐ ───> [gzip] ───> [archive]
                      │          │      │ tee │
row 1:  (idle)   ───> │ validate │ ───> └─────┘ ───> [summary]
                      │          │
row 2:  (idle)   ───> └──────────┘ ───> [rejects]
```

```java
DataPipes.init()
         .writer("orders", fileSource(dir.resolve("orders-eu.csv")))
             .joiner("validate", VALIDATE)
             .joiner("tee", TEE)
             .joiner("gzip", GZIP)
             .reader("archive", fileSink(dir.resolve("orders-valid.csv.gz")))
         .writerIdle()
             .joinerCombine()                 // validate covers row 1
             .joinerCombine()                 // tee covers row 1
             .reader("summary", SUMMARY)
         .writerIdle()
             .joinerCombine()                 // validate covers row 2
             .reader("rejects", fileSink(dir.resolve("orders-rejected.csv")))
         .done()
         .displayNet()
         .doStream();
```

```
row 0:  W orders --> J validate[0] --> J tee[0]  --> J gzip    --> R archive
row 1:  W Idle   --> J validate[1] --> J tee[1]  --> R summary
row 2:  W Idle   --> J validate[2] --> R rejects
```

`validate` now covers 3 rows:

| Stream   | Row | What it is                                           |
|----------|-----|------------------------------------------------------|
| `in[0]`  | 0   | the EU orders                                        |
| `in[1]`  | 1   | idle (empty)                                         |
| `in[2]`  | 2   | idle (empty)                                         |
| `out[0]` | 0   | good lines, to `tee`                                 |
| `out[1]` | 1   | goes to `tee`'s `in[1]`. `VALIDATE` writes nothing here. |
| `out[2]` | 2   | bad lines, to `rejects` (still the last one)         |

And `tee` covers 2 rows:

| Stream   | Row | What it is                         |
|----------|-----|------------------------------------|
| `in[0]`  | 0   | good lines from `validate`         |
| `in[1]`  | 1   | empty, ignored by `TEE`            |
| `out[0]` | 0   | to `gzip`, then to the archive     |
| `out[1]` | 1   | to `summary`                       |

**Why is the summary in row 1 and not row 2?** A combine always joins the row directly above. `tee` is in row 0, so its second row has to be row 1. If the rejects were in row 1, `tee` could not reach the summary.

`VALIDATE` didn't change at all. It still sends bad lines to its last output, which is now `out[2]`.

## 18. Step 4: add the US orders

Look at the diagram from step 3: row 1 starts with an idle writer, and `validate` already reads `in[1]`. Adding the US file is just a matter of **replacing that placeholder with a real writer**. Nothing else changes.

```
row 0:  [eu-orders] ───> ┌──────────┐ ───> ┌─────┐ ───> [gzip] ───> [archive]
                         │          │      │ tee │
row 1:  [us-orders] ───> │ validate │ ───> └─────┘ ───> [summary]
                         │          │
row 2:  (idle)      ───> └──────────┘ ───> [rejects]
```

The final `main`:

```java
public static void main(String[] args) throws DataPipeException {
    Path dir = Path.of(args.length > 0 ? args[0] : ".");

    DataPipes.init()
             .writer("eu-orders", fileSource(dir.resolve("orders-eu.csv")))
                 .joiner("validate", VALIDATE)
                 .joiner("tee", TEE)
                 .joiner("gzip", GZIP)
                 .reader("archive", fileSink(dir.resolve("orders-valid.csv.gz")))
             .writer("us-orders", fileSource(dir.resolve("orders-us.csv")))
                 .joinerCombine()                    // validate continues into this row
                 .joinerCombine()                    // tee continues into this row
                 .reader("summary", SUMMARY)
             .writerIdle()                           // no third source: placeholder
                 .joinerCombine()                    // validate continues into this row too
                 .reader("rejects", fileSink(dir.resolve("orders-rejected.csv")))
             .done()
             .displayNet()
             .doStream();
}
```

Run it with the folder that has the two CSV files:

```
java OrderPipeline ./data
```

Output:

```
row 0:  W eu-orders --> J validate[0] --> J tee[0]  --> J gzip    --> R archive
row 1:  W us-orders --> J validate[1] --> J tee[1]  --> R summary
row 2:  W Idle      --> J validate[2] --> R rejects

CA  42.00
DE  49.90
FR  120.00
IT  15.50
US  99.99
```

`orders-rejected.csv`:

```
1003,DE,abc
2002,US,-5.00
2004,,10.00
```

`orders-valid.csv.gz` (after unzipping):

```
1001,DE,49.90
1002,FR,120.00
1004,IT,15.50
2001,US,99.99
2003,CA,42.00
```

That's 8 workers and 8 threads. Each input file is read once, nothing is loaded fully into memory, and all three results are produced in the same run.

## 19. Why this pipeline does not get stuck

Pipes are small, holding 1 KB each. When a pipe is full, the worker writing to it **waits** until someone reads from it. When it is empty, the worker reading from it waits until someone writes. Waiting is normal. Being stuck forever is the problem. That is a **deadlock**.

Our pipeline is safe because:

- **Every output has its own reader thread that keeps reading.** `validate` writes good and bad lines in whatever order they come. Both `tee` and `rejects` keep emptying their pipes, so `validate` never waits forever.
- **The same goes for `tee`.** `gzip` and `summary` each read on their own thread.
- **`validate` reads the EU file to the end, then the US file.** While it reads the EU file, the `us-orders` writer fills its 1 KB pipe and waits. That's fine. It continues as soon as `validate` gets to `in[1]`.

**How you can get stuck.** One worker writes a lot to `out[0]` and only then to `out[1]`. The worker on the other side reads `in[1]` first and only then `in[0]`. Each waits for the other forever.

```java
// writer side                          // reader side (same two pipes)
out[0].write(bigData);  // waits...     in[1].transferTo(x);  // waits...
out[1].write(bigData);                  in[0].transferTo(x);
```

To avoid it:

- read pipes in the **same order** they are written; or
- **mix** them: handle a little of each pipe per loop (like `zip` and `swap` in Part 2); or
- give each pipe its **own reader worker** (like this order pipeline does).

## 20. When something goes wrong

Say `orders-eu.csv` is missing. `fileSource` throws a `WriteException`. Then:

1. The library closes all the pipes of the failed worker.
2. Any worker still using those pipes gets an `IOException` (`Pipe closed`) and fails too, so nothing is left waiting forever.
3. `doStream()` waits for all workers to stop, then throws **one** `DataPipeException`. Its cause is the first error. Any other errors are attached as "suppressed".

```java
try {
    pipes.doStream();
} catch (DataPipeException e) {
    System.err.println("Pipeline failed: " + e.getCause());
    for (Throwable other : e.getSuppressed()) {
        System.err.println("  also: " + other);
    }
}
```

Things to keep in mind:

- **Output files may be half written or empty after a failure.** For example, with a missing input file the archive and rejects files are still created, but empty. In real jobs, write to temporary files and rename them only after `doStream()` succeeds.
- **Always throw the library's exceptions** (`WriteException`, `JoinException`, `ReadException`). If a `RuntimeException` escapes a worker, the library treats its pipes as if the worker had finished normally. The next worker then sees a normal "end of data" and continues with incomplete data. `doStream()` throws a `CompletionException` instead of a `DataPipeException`.
- That's why the workers above use `readLine()` loops and not `BufferedReader.lines()`: `lines()` wraps `IOException` in an unchecked `UncheckedIOException`.

## 21. A safety timeout

If you are not sure a network can never get stuck, add a timeout. `closeAllPipedStreams()` closes every pipe. The waiting workers then fail, and `doStream()` returns with a `DataPipeException`.

```java
DataPipes pipes = DataPipes.init()
                           /* ... rows ... */
                           .done();

ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
ScheduledFuture<?> timeout = timer.schedule(() -> {
    try {
        pipes.closeAllPipedStreams();
    } catch (DataPipeException e) {
        // nothing more to do
    }
}, 30, TimeUnit.MINUTES);

try {
    pipes.doStream();
} finally {
    timeout.cancel(false);
    timer.shutdownNow();
}
```

## 22. Using your own thread pool

`doStream()` creates a thread pool with exactly one thread per worker and shuts it down at the end. To use your own pool:

```java
ExecutorService pool = Executors.newCachedThreadPool();
try {
    pipes.doStream(pool);
} finally {
    pool.shutdown();
}
```

The pool **must be able to run all workers at the same time**. Our order pipeline has 8 workers. With a pool of 4 threads, 4 workers would wait for a thread that never comes free, and the pipeline would hang.

---

# Cheat sheet

**Building**

| You want to…                                 | Call                                 |
|----------------------------------------------|--------------------------------------|
| start a new row with a new source            | `writer(name, fi)`                   |
| start a new row with no source               | `writerIdle()`                       |
| start a new row, same writer as row above    | `writerCombine()`                    |
| add a new step to the row                    | `joiner(name, fi)`                   |
| add a step that does nothing                 | `joinerIdle()`                       |
| continue the joiner above into this row      | `joinerCombine()`                    |
| end the row with a new destination           | `reader(name, fi)`                   |
| end the row with no destination              | `readerIdle()`                       |
| end the row, same reader as row above        | `readerCombine()`                    |
| finish building                              | `done()`                             |

**Rules**

1. A row is `writer → joiners (zero or more) → reader`.
2. `...Combine()` creates no new worker. It reuses one from the row **directly above**: `writerCombine()` gets 1 more output, `joinerCombine()` (same position) gets 1 more input and 1 more output, and `readerCombine()` gets 1 more input.
3. For a worker that covers several rows, `in[i]` and `out[i]` belong to its i-th row, counted from its top row and starting at 0.
4. An idle worker is a real worker with empty code. When it finishes, its pipes are closed: its outputs give "end of data" at once, and its inputs reject writes. Never write to a pipe that goes to an idle joiner or idle reader.
5. Rows that share a worker must be next to each other.
6. The first row can't use `...Idle` or `...Combine`. The compiler stops you.

**Before running a new network**

- [ ] Draw it. Mark which workers cover more than one row.
- [ ] Run `displayNet()` and compare it with your drawing: every row, every `W` / `J` / `R`, and every `[i]` index.
- [ ] Check every `in[i]` and `out[i]` against rule 3.
- [ ] Make sure no worker can get stuck waiting for another (see [section 19](#19-why-this-pipeline-does-not-get-stuck)).
- [ ] Throw `WriteException`, `JoinException` or `ReadException`, never unchecked exceptions.
- [ ] If you pass your own thread pool, make sure it has at least as many threads as there are workers.
