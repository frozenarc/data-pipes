package org.frozenarc.datapipes;

import org.frozenarc.datapipes.joiner.JoinException;
import org.frozenarc.datapipes.joiner.StreamsJoinerFI;
import org.frozenarc.datapipes.reader.ReadException;
import org.frozenarc.datapipes.reader.StreamsReaderFI;
import org.frozenarc.datapipes.writer.StreamsWriterFI;
import org.frozenarc.datapipes.writer.WriteException;
import org.junit.jupiter.api.Test;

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
import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Real-life example from TUTORIAL.md (Part 3): EU and US order files are validated,
 * good orders are archived as gzip and summarised per country, bad orders go to a rejects file.
 *
 * <pre>
 * row 0:  [eu-orders] ───> ┌──────────┐ ───> ┌─────┐ ───> [gzip] ───> [archive]
 *                          │          │      │ tee │
 * row 1:  [us-orders] ───> │ validate │ ───> └─────┘ ───> [summary]
 *                          │          │
 * row 2:  (none)      ───> └──────────┘ ───> [rejects]
 * </pre>
 */
public class OrderPipelineTest {

    // ---------- small helpers ----------

    private static BufferedReader lines(InputStream in) {
        return new BufferedReader(new InputStreamReader(in, UTF_8));
    }

    private static BufferedWriter text(OutputStream out) {
        return new BufferedWriter(new OutputStreamWriter(out, UTF_8));
    }

    private static void writeLine(BufferedWriter w, String line) throws IOException {
        w.write(line);
        w.newLine();
    }

    // A line is valid when it looks like: orderId,COUNTRY,amount  (amount > 0)
    private static boolean isValid(String line) {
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
    private static StreamsWriterFI fileSource(Path file) {
        return out -> {
            try (InputStream in = Files.newInputStream(file)) {
                in.transferTo(out[0]);
            } catch (IOException e) {
                throw new WriteException(e);
            }
        };
    }

    // ---------- joiners ----------

    // Reads every input, one after another (the noWriter() input is simply empty).
    // Good lines -> out[0], bad lines -> the last output.
    private static final StreamsJoinerFI VALIDATE = (in, out) -> {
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
    private static final StreamsJoinerFI TEE = (in, out) -> {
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
    private static final StreamsJoinerFI GZIP = (in, out) -> {
        try (GZIPOutputStream gz = new GZIPOutputStream(out[0])) {
            in[0].transferTo(gz);
        } catch (IOException e) {
            throw new JoinException(e);
        }
    };

    // ---------- readers ----------

    // Saves the pipe into a file.
    private static StreamsReaderFI fileSink(Path file) {
        return in -> {
            try (OutputStream out = Files.newOutputStream(file)) {
                in[0].transferTo(out);
            } catch (IOException e) {
                throw new ReadException(e);
            }
        };
    }

    // Adds up the amount per country and prints the totals.
    private static final StreamsReaderFI SUMMARY = in -> {
        try (BufferedReader r = lines(in[0])) {
            Map<String, BigDecimal> totals = new TreeMap<>();
            String line;
            while ((line = r.readLine()) != null) {
                String[] f = line.split(",");
                totals.merge(f[1], new BigDecimal(f[2]), BigDecimal::add);
            }
            System.out.println("Summary:");
            totals.forEach((country, total) -> System.out.println("  " + country + "  " + total));
        } catch (IOException e) {
            throw new ReadException(e);
        }
    };

    // ---------- the network ----------

    @Test
    public void test() throws Exception {
        Path input = Paths.get(getClass().getResource("/orders").toURI());
        Path output = Files.createTempDirectory("orders-out");

        Path archive = output.resolve("orders-valid.csv.gz");
        Path rejected = output.resolve("orders-rejected.csv");

        DataPipes.init()
                 .writer("eu-orders", fileSource(input.resolve("orders-eu.csv")))
                     .joiner("validate", VALIDATE)
                     .joiner("tee", TEE)
                     .joiner("gzip", GZIP)
                     .reader("archive", fileSink(archive))
                 .writer("us-orders", fileSource(input.resolve("orders-us.csv")))
                     .joinerAbove()                      // validate continues into this row
                     .joinerAbove()                      // tee continues into this row
                     .reader("summary", SUMMARY)
                 .noWriter()                             // no third source: validate reads an empty stream here
                     .joinerAbove()                      // validate continues into this row too
                     .reader("rejects", fileSink(rejected))
                 .done()
                 .displayNet()
                 .doStream();

        System.out.println();
        System.out.println("Output folder: " + output);

        System.out.println();
        System.out.println("Archived (" + archive.getFileName() + ", unzipped):");
        try (InputStream gz = new GZIPInputStream(Files.newInputStream(archive))) {
            gz.transferTo(System.out);
        }

        System.out.println();
        System.out.println("Rejected (" + rejected.getFileName() + "):");
        Files.readAllLines(rejected).forEach(System.out::println);
    }
}
