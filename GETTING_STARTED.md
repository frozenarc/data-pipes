# Getting started with data-pipes

This page takes you from zero to a running pipeline in a few minutes, and shows you how to check your wiring with `displayNet()`.

For the full story (`...Above()`, `no...()`, and a real-life project built step by step), continue with the [TUTORIAL](TUTORIAL.md).

---

## 1. What you need

- **Java 25** or newer
- **Maven** (or any build tool that reads Maven dependencies)

## 2. Add the dependency

```xml
<dependency>
    <groupId>org.frozenarc</groupId>
    <artifactId>data-pipes</artifactId>
    <version>1.2.0</version>
</dependency>
```

Or build it from source and install it into your local Maven repository:

```bash
git clone https://github.com/frozenarc/data-pipes.git
cd data-pipes
mvn clean install
```

> **Logging:** data-pipes logs through the SLF4J API only. Add the SLF4J provider your app already uses (Logback, Log4j 2, `slf4j-simple`, ...). Without one, SLF4J prints a one-time warning and the library logs nothing.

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
| `(none)`         | An empty place made by `noWriter()`, `noJoiner()` or `noReader()`. Nothing runs there. |
| `+---+` box      | A worker that covers more than one row (made with `...Above()`), drawn **once**, across those rows. |

### Reading a box

A box is one worker. Its rows give the index into its arrays: the **top** row of the box uses `in[0]` and `out[0]`, the next row `in[1]` and `out[1]`, and so on.

A joiner that splits one stream into two:

```
row 0:  W source --> +---------+ --> R X
                     | J split |
row 1:  W (none) --> +---------+ --> R Y
```

Read it like this:

- `split` is **one** worker covering rows 0 and 1.
- Row 0 is its top row: `split` reads `in[0]` (from `source`) and writes `out[0]` (to `X`).
- Row 1 is its second row: `split` reads `in[1]` (empty, because row 1 has no writer) and writes `out[1]` (to `Y`).

So the code of `split` must write to `out[0]` for X and to `out[1]` for Y.

### Example: the order pipeline from the tutorial

```
row 0:  W eu-orders --> +------------+ --> +-------+ --> J gzip    --> R archive
                        |            |     | J tee |
row 1:  W us-orders --> | J validate | --> +-------+ --> R summary
                        |            |
row 2:  W (none)    --> +------------+ --> R rejects
```

- `validate` covers rows 0 to 2: it has `in[0..2]` and `out[0..2]`.
- `tee` covers rows 0 and 1: it has `in[0..1]` and `out[0..1]`.
- `gzip` covers only row 0, so it is not a box: just `in[0]` and `out[0]`.
- Row 2 has no source of its own (`noWriter()`), so `validate`'s `in[2]` is empty.

### Spotting mistakes

The builder checks every `...Above()` call. If there is no worker of the right kind above, building stops with a `DataPipeException` that says where and what it found:

```
row 1, position 2: joinerAbove() found reader "R" above, expected a joiner
row 1, position 2: joinerAbove() found nothing above, row 0 is shorter
row 2, position 1: joinerAbove() found an empty place above (noJoiner()), there is no joiner to reuse
```

Positions count from 0, like the rows: position 0 is the writer.

Some mistakes are still valid networks, just not the one you meant. `displayNet()` shows them:

| What you see                                    | What it means                                                                 |
|-------------------------------------------------|-------------------------------------------------------------------------------|
| two separate workers where you expected one box | you created a **new** worker (`joiner(...)`) instead of reusing the one above (`joinerAbove()`). |
| a box where you expected two separate workers   | you used `...Above()` when you meant to create a new worker.                  |
| a box covering more or fewer rows than your code expects | your worker reads or writes the wrong `in[i]` / `out[i]`.            |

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

Always throw `WriteException`, `JoinException` or `ReadException` from your workers, never unchecked exceptions. The [tutorial](TUTORIAL.md#16-when-something-goes-wrong) explains why.

---

## 6. Where to go next

| You want to…                                         | Read                                                              |
|------------------------------------------------------|-------------------------------------------------------------------|
| look up a term (pipe, row, position, box, ...)       | [Tutorial: Key terms](TUTORIAL.md#key-terms)                      |
| run several pipelines side by side                   | [Tutorial §5: Many rows](TUTORIAL.md#5-many-rows)                 |
| split, merge or route data between rows             | [Tutorial §6: Above](TUTORIAL.md#6-above-one-worker-more-than-one-row) |
| fill a row that has no source or no destination      | [Tutorial §7: No](TUTORIAL.md#7-no-an-empty-place)                 |
| see a real project built step by step                | [Tutorial Part 3: the order pipeline](TUTORIAL.md#9-the-story)   |
| avoid pipelines that get stuck                       | [Tutorial §15: Deadlocks](TUTORIAL.md#15-why-this-pipeline-does-not-get-stuck) |
| run the order pipeline right now                     | `mvn test -Dtest=OrderPipelineTest`                                |
