# Getting started with data-pipes

This page takes you from zero to a running pipeline in a few minutes, and shows you how to check your wiring with `displayNet()`.

For the full story (combine, idle, and a real-life project built step by step), continue with the [TUTORIAL](TUTORIAL.md).

---

## 1. What you need

- **Java 11** or newer
- **Maven** (or any build tool that reads Maven dependencies)

## 2. Add the dependency

```xml
<dependency>
    <groupId>org.frozenarc</groupId>
    <artifactId>data-pipes</artifactId>
    <version>1.1.0</version>
</dependency>
```

Or build it from source and install it into your local Maven repository:

```bash
git clone https://github.com/frozenarc/data-pipes.git
cd data-pipes
mvn clean install -Dgpg.skip
```

> **Logging:** data-pipes logs through SLF4J and brings Logback with it as a `runtime` dependency. If your app uses a different logging library, exclude `ch.qos.logback:logback-classic` and `ch.qos.logback:logback-core`.

## 3. Your first pipeline

Three steps, all running at the same time:

```
[read] ───> [upper] ───> [print]
```

- **read** (a writer) produces some text.
- **upper** (a joiner) turns every letter into upper case.
- **print** (a reader) prints whatever arrives.

```java
import org.frozenarc.datapipes.DataPipeException;
import org.frozenarc.datapipes.DataPipes;
import org.frozenarc.datapipes.joiner.JoinException;
import org.frozenarc.datapipes.joiner.StreamsJoinerFI;
import org.frozenarc.datapipes.reader.ReadException;
import org.frozenarc.datapipes.reader.StreamsReaderFI;
import org.frozenarc.datapipes.writer.StreamsWriterFI;
import org.frozenarc.datapipes.writer.WriteException;

import java.io.IOException;

import static java.nio.charset.StandardCharsets.UTF_8;

public class FirstPipeline {

    public static void main(String[] args) throws DataPipeException {

        // Writer: produces some text
        StreamsWriterFI read = out -> {
            try {
                out[0].write("hello\ndata-pipes\n".getBytes(UTF_8));
            } catch (IOException e) {
                throw new WriteException(e);
            }
        };

        // Joiner: upper-cases every byte it receives
        StreamsJoinerFI upper = (in, out) -> {
            try {
                int b;
                while ((b = in[0].read()) != -1) {
                    out[0].write(Character.toUpperCase(b));
                }
            } catch (IOException e) {
                throw new JoinException(e);
            }
        };

        // Reader: prints whatever arrives
        StreamsReaderFI print = in -> {
            try {
                in[0].transferTo(System.out);
            } catch (IOException e) {
                throw new ReadException(e);
            }
        };

        DataPipes.init()
                 .writer("read", read).joiner("upper", upper).reader("print", print)
                 .done()
                 .displayNet()
                 .doStream();
    }
}
```

Run it. You'll see:

```
row 0:  W read --> J upper --> R print

HELLO
DATA-PIPES
```

The first line is the network, printed by `displayNet()`. The rest is the data that went through the pipeline.

### What each call does

| Call                         | What it does                                                                 |
|------------------------------|------------------------------------------------------------------------------|
| `DataPipes.init()`           | Starts a new network.                                                        |
| `.writer(name, fi)`          | Starts a row with a writer.                                                  |
| `.joiner(name, fi)`          | Adds a step to the row. Optional; you can add as many as you like.            |
| `.reader(name, fi)`          | Ends the row with a reader.                                                  |
| `.done()`                    | Finishes building.                                                           |
| `.displayNet()`              | Prints the network so you can check it.                                     |
| `.doStream()`                | Runs every worker on its own thread and waits until all of them are done.    |

### Three rules for every worker

1. **Read from `in[...]`, write to `out[...]`.** They are plain Java streams, so use any library you like on them.
2. **Don't worry about closing.** When your worker returns, the library closes its streams. That is how the next worker learns the data has ended.
3. **Wrap errors** in the worker's own exception: `WriteException`, `JoinException` or `ReadException`.

---

## 4. Check the wiring with `displayNet()`

`displayNet()` prints your network **before** it runs, so you can check it against what you had in mind.

### How to call it

Call it after `done()`. It returns the same `DataPipes`, so you can keep chaining:

```java
DataPipes.init()
         .writer("read", read).joiner("upper", upper).reader("print", print)
         .done()
         .displayNet()   // print the network...
         .doStream();    // ...then run it
```

Or keep the network in a variable, print it, and run it later:

```java
DataPipes pipes = DataPipes.init()
                           .writer("read", read).joiner("upper", upper).reader("print", print)
                           .done();

pipes.displayNet();
pipes.doStream();
```

It prints to standard output as one block, so output from other threads can't get mixed into it.

### How to read it

```
row 0:  W read --> J upper --> R print
```

| Part             | Meaning                                                                  |
|------------------|--------------------------------------------------------------------------|
| `row 0:`         | One line per row, numbered from 0 in the order you built them.          |
| `W` / `J` / `R`  | The kind of worker: **W**riter, **J**oiner or **R**eader.               |
| `read`, `upper`… | The name you gave the worker.                                            |
| `-->`            | A pipe: data flows from left to right.                                   |
| `Idle`           | A placeholder worker made by `writerIdle()`, `joinerIdle()` or `readerIdle()`. |
| `[0]`, `[1]`, …  | Only on a worker that covers more than one row (made with `...Combine()`). The number is the index this row uses in that worker's `in[]` and `out[]`. |

The columns are lined up, so a worker that covers several rows sits in a straight vertical line.

### Example: a worker that covers two rows

A joiner that splits one stream into two:

```
row 0:  [source] ───> ┌───────┐ ───> [X]
                      │ split │
row 1:  (idle)   ───> └───────┘ ───> [Y]
```

`displayNet()` prints:

```
row 0:  W source --> J split[0] --> R X
row 1:  W Idle   --> J split[1] --> R Y
```

Read it like this:

- `split` appears in both rows, so it is **one** worker covering two rows.
- `split[0]`: in row 0, `split` reads `in[0]` (from `source`) and writes `out[0]` (to `X`).
- `split[1]`: in row 1, `split` reads `in[1]` (from the idle writer, which is empty) and writes `out[1]` (to `Y`).

So the code of `split` must write to `out[0]` for X and to `out[1]` for Y. **The numbers in brackets tell you which array index to use.**

### Example: the order pipeline from the tutorial

```
row 0:  W eu-orders --> J validate[0] --> J tee[0]  --> J gzip    --> R archive
row 1:  W us-orders --> J validate[1] --> J tee[1]  --> R summary
row 2:  W Idle      --> J validate[2] --> R rejects
```

- `validate` covers rows 0 to 2: it has `in[0..2]` and `out[0..2]`.
- `tee` covers rows 0 and 1: it has `in[0..1]` and `out[0..1]`.
- `gzip` covers only row 0, so it has no brackets: just `in[0]` and `out[0]`.
- Row 2 has no source of its own, so it starts with an `Idle` writer.

### Spotting mistakes

The builder checks very little, so `displayNet()` is your best friend. Look for:

| What you see                                    | What it means                                                                 |
|-------------------------------------------------|-------------------------------------------------------------------------------|
| an `R` in the middle of a row                   | a `joinerCombine()` attached to a **reader** in the row above, not a joiner. Data in that row will be lost. |
| a worker without brackets where you expected a combine | you created a **new** worker (`joiner(...)`) instead of combining (`joinerCombine()`). |
| the same name with brackets where you expected two workers | you combined when you meant to create a new worker.                |
| a bracket number different from what your code uses | your worker reads or writes the wrong `in[i]` / `out[i]`.               |

Example of the first mistake. The row above ends with reader `R` at position 1, and row 1 calls `joinerCombine()` at position 1:

```
row 0:  W A --> R R[0]
row 1:  W B --> R R[1] --> R Y        <- R is a reader, but it sits where a joiner should be
```

> **Tip:** draw your network first (boxes and arrows on paper are fine), then compare the drawing with `displayNet()` line by line. It takes seconds and saves a lot of debugging.

---

## 5. When something goes wrong

If any worker throws, `doStream()` waits for all workers to stop and then throws **one** `DataPipeException`. The first error is its cause; other errors are attached as suppressed exceptions.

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

Always throw `WriteException`, `JoinException` or `ReadException` from your workers, never unchecked exceptions. The [tutorial](TUTORIAL.md#20-when-something-goes-wrong) explains why.

---

## 6. Where to go next

| You want to…                                         | Read                                                              |
|------------------------------------------------------|-------------------------------------------------------------------|
| run several pipelines side by side                   | [Tutorial §6: Many rows](TUTORIAL.md#6-many-rows)                 |
| split, merge or route data between rows             | [Tutorial §7: Combine](TUTORIAL.md#7-combine-one-worker-more-than-one-row) |
| fill a row that has no source or no destination      | [Tutorial §8: Idle](TUTORIAL.md#8-idle-an-empty-placeholder)      |
| see a real project built step by step                | [Tutorial Part 3: the order pipeline](TUTORIAL.md#13-the-story)   |
| avoid pipelines that get stuck                       | [Tutorial §19: Deadlocks](TUTORIAL.md#19-why-this-pipeline-does-not-get-stuck) |
| run the order pipeline right now                     | `mvn test -Dgpg.skip -Dtest=OrderPipelineTest`                     |
