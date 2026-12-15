package org.frozenarc.datapipes;

import org.frozenarc.datapipes.joiner.JoinException;
import org.frozenarc.datapipes.reader.ReadException;
import org.frozenarc.datapipes.writer.WriteException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * no...() places have no worker and no thread, ...Above() calls are checked while building.
 */
public class NoAndAboveTest {

    private static String all(InputStream in) throws IOException {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    public void noWriterIsEmptyAndNoReaderDiscards() throws Exception {
        AtomicInteger noWriterRead = new AtomicInteger();
        AtomicReference<String> got = new AtomicReference<>();

        // 3 real workers (src, split, X): placeholders take no thread, so a pool of 3 is enough
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            DataPipes.init()
                     .writer("src", out -> {
                         try {
                             out[0].write("hello".getBytes(StandardCharsets.UTF_8));
                         } catch (IOException e) {
                             throw new WriteException(e);
                         }
                     })
                     .joiner("split", (in, out) -> {
                         try {
                             out[0].write(all(in[0]).getBytes(StandardCharsets.UTF_8));
                             out[1].write(new byte[1_000_000]); // far more than a pipe buffer: no reader, no hang
                             noWriterRead.set(in[1].read());
                         } catch (IOException e) {
                             throw new JoinException(e);
                         }
                     })
                     .reader("X", in -> {
                         try {
                             got.set(all(in[0]));
                         } catch (IOException e) {
                             throw new ReadException(e);
                         }
                     })
                     .noWriter().joinerAbove().noReader()
                     .done()
                     .displayNet()
                     .doStream(executor);
        } finally {
            executor.shutdown();
        }

        assertEquals("hello", got.get());
        assertEquals(-1, noWriterRead.get());
    }

    @Test
    public void noJoinerDiscardsLeftAndIsEmptyRight() throws Exception {
        AtomicInteger noJoinerRead = new AtomicInteger();

        DataPipes.init()
                 .writer("A", Util.idleWriterFI).reader("R0", Util.idleReaderFI)
                 .writer("src", out -> {
                     try {
                         out[0].write(new byte[1_000_000]); // no joiner takes it: discarded
                     } catch (IOException e) {
                         throw new WriteException(e);
                     }
                 })
                 .noJoiner()
                 .reader("R", in -> {
                     try {
                         noJoinerRead.set(in[0].read());
                     } catch (IOException e) {
                         throw new ReadException(e);
                     }
                 })
                 .done()
                 .doStream();

        assertEquals(-1, noJoinerRead.get());
    }

    @Test
    public void joinerAboveFindsReader() {
        DataPipeException e = assertThrows(DataPipeException.class, () ->
                DataPipes.init()
                         .writer("A", Util.idleWriterFI).joiner("J", Util.idleJoinerFI).reader("R", Util.idleReaderFI)
                         .writer("B", Util.idleWriterFI).joinerAbove().joinerAbove());
        assertEquals("row 1, position 2: joinerAbove() found reader \"R\" above, expected a joiner", e.getMessage());
    }

    @Test
    public void joinerAboveFindsNothing() {
        DataPipeException e = assertThrows(DataPipeException.class, () ->
                DataPipes.init()
                         .writer("A", Util.idleWriterFI).reader("R", Util.idleReaderFI)
                         .writer("B", Util.idleWriterFI).joiner("K", Util.idleJoinerFI).joinerAbove());
        assertEquals("row 1, position 2: joinerAbove() found nothing above, row 0 is shorter", e.getMessage());
    }

    @Test
    public void joinerAboveFindsEmptyPlace() {
        DataPipeException e = assertThrows(DataPipeException.class, () ->
                DataPipes.init()
                         .writer("A", Util.idleWriterFI).joiner("J", Util.idleJoinerFI).reader("R", Util.idleReaderFI)
                         .writer("B", Util.idleWriterFI).noJoiner().reader("S", Util.idleReaderFI)
                         .writer("C", Util.idleWriterFI).joinerAbove());
        assertEquals("row 2, position 1: joinerAbove() found an empty place above (noJoiner()), there is no joiner to reuse", e.getMessage());
    }

    @Test
    public void writerAboveFindsEmptyPlace() {
        DataPipeException e = assertThrows(DataPipeException.class, () ->
                DataPipes.init()
                         .writer("A", Util.idleWriterFI).reader("R", Util.idleReaderFI)
                         .noWriter().reader("S", Util.idleReaderFI)
                         .writerAbove());
        assertEquals("row 2, position 0: writerAbove() found an empty place above (noWriter()), there is no writer to reuse", e.getMessage());
    }

    @Test
    public void readerAboveFindsEmptyPlace() {
        DataPipeException e = assertThrows(DataPipeException.class, () ->
                DataPipes.init()
                         .writer("A", Util.idleWriterFI).reader("R", Util.idleReaderFI)
                         .writer("B", Util.idleWriterFI).noReader()
                         .writer("C", Util.idleWriterFI).readerAbove());
        assertEquals("row 2, position 1: readerAbove() found an empty place above (noReader()), there is no reader to reuse", e.getMessage());
    }
}
