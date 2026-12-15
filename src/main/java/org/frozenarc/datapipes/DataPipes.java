package org.frozenarc.datapipes;

import org.frozenarc.datapipes.common.JoinerReaderBuilder;
import org.frozenarc.datapipes.common.WriterFinisherBuilder;
import org.frozenarc.datapipes.common.WriterFirstPipeBuilder;
import org.frozenarc.datapipes.joiner.StreamsJoiner;
import org.frozenarc.datapipes.joiner.StreamsJoinerFI;
import org.frozenarc.datapipes.reader.StreamsReader;
import org.frozenarc.datapipes.reader.StreamsReaderFI;
import org.frozenarc.datapipes.writer.StreamsWriter;
import org.frozenarc.datapipes.writer.StreamsWriterFI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Date: 26-12-2024 17:10
 * Author: manan
 * The main class being used to create multiple data pipes (streams) architecture
 */
public class DataPipes implements WriterFinisherBuilder, JoinerReaderBuilder {

    private static final Logger log = LoggerFactory.getLogger(DataPipes.class);

    private final List<List<WorkerWrapper>> net = new ArrayList<>();
    private final List<WorkerWrapper> workers = new ArrayList<>();
    private final List<Pipe> pipedStreams = new ArrayList<>();

    private static final String NONE = "(none)";

    /**
     * default private constructor, so no one can create instance of the class without caling `init`
     */
    private DataPipes() {

    }

    /**
     * The method would be called first
     * @return instance of WriterFirstPipeBuilder, so only required method would be exposed to create first pipe
     */
    public static WriterFirstPipeBuilder init() {
        return new DataPipes();
    }

    /**
     * The method accepts StreamsWriter instance and set it as a writer of a pipe.
     * @param writer StreamsWriter
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException e
     */
    public JoinerReaderBuilder writer(StreamsWriter writer) throws DataPipeException {
        WorkerWrapper worker = new WorkerWrapper(writer);
        setWriter(worker);
        workers.add(worker);
        return this;
    }

    /**
     * The method accepts name of writer and StreamsWriterFI (functional interface) instance to create and set it as a writer of a pipe.
     * @param name of StreamsWriter
     * @param writerFI StreamsWriterFI
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException e
     */
    public JoinerReaderBuilder writer(String name, StreamsWriterFI writerFI) throws DataPipeException {
        return writer(Util.writer(name, writerFI));
    }

    /**
     * No writer in this row: the next worker's input for this row is empty (end of data straight away).
     * No worker and no thread is created.
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     */
    public JoinerReaderBuilder noWriter() {
        WorkerWrapper none = WorkerWrapper.placeholder(Util.writer(NONE, Util.idleWriterFI));
        none.addNextPipedStream(new NullPipe());
        List<WorkerWrapper> pipe = new ArrayList<>();
        pipe.add(none);
        net.add(pipe);
        return this;
    }

    /**
     * Same as {@link #noWriter()}
     * @param _a the alignment parameter only available to arrange one worker below above one, so whole structure would become easy to verify.
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     */
    public JoinerReaderBuilder noWriter(String _a) {
        return noWriter();
    }

    /**
     * The writer of the row above also writes this row: it gets one more output stream.
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException when the row above has no writer to reuse
     */
    public JoinerReaderBuilder writerAbove() throws DataPipeException {
        int row = net.size();
        WorkerWrapper worker = checkAbove("writerAbove", row, 0, getFirstWorker(net.get(row - 1)), "W");
        setWriter(worker);
        return this;
    }

    /**
     * Same as {@link #writerAbove()}
     * @param _a the alignment parameter only available to arrange one worker below above one, so whole structure would become easy to verify.
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException when the row above has no writer to reuse
     */
    public JoinerReaderBuilder writerAbove(String _a) throws DataPipeException {
        return writerAbove();
    }

    private void setWriter(WorkerWrapper worker) throws DataPipeException {
        PipedStream pipedStream = new PipedStream();
        worker.addNextPipedStream(pipedStream);
        List<WorkerWrapper> pipe = new ArrayList<>();
        pipe.add(worker);
        net.add(pipe);
        pipedStreams.add(pipedStream);
    }

    /**
     * The method accepts StreamsJoiner instance and set it as a joiner of a pipe.
     * @param joiner StreamsJoiner
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException e
     */
    public JoinerReaderBuilder joiner(StreamsJoiner joiner) throws DataPipeException {
        List<WorkerWrapper> pipe = getLatestPipe(net);
        WorkerWrapper prevWorker = getLatestWorker(pipe);
        WorkerWrapper worker = new WorkerWrapper(joiner);
        setJoiner(worker, prevWorker, pipe);
        workers.add(worker);
        return this;
    }

    /**
     * The method accepts name of joiner and StreamsJoinerFI (functional interface) instance to create and set it as a joiner of a pipe.
     * @param name of StreamsJoiner
     * @param joinerFI StreamsJoinerFI
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException e
     */
    public JoinerReaderBuilder joiner(String name, StreamsJoinerFI joinerFI) throws DataPipeException {
        return joiner(Util.joiner(name, joinerFI));
    }

    /**
     * No joiner in this row: what the previous worker writes for this row is discarded,
     * and the next worker's input for this row is empty. No worker and no thread is created.
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     */
    public JoinerReaderBuilder noJoiner() {
        List<WorkerWrapper> pipe = getLatestPipe(net);
        pipedStreams.remove(getLatestWorker(pipe).replaceNextPipedStream(new NullPipe()));
        WorkerWrapper none = WorkerWrapper.placeholder(Util.joiner(NONE, Util.idleJoinerFI));
        none.addNextPipedStream(new NullPipe());
        pipe.add(none);
        return this;
    }

    /**
     * Same as {@link #noJoiner()}
     * @param _a the alignment parameter only available to arrange one worker below above one, so whole structure would become easy to verify.
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     */
    public JoinerReaderBuilder noJoiner(String _a) {
        return noJoiner();
    }

    /**
     * The joiner at the same position in the row above also joins this row: it gets one more input and one more output stream.
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException when there is no joiner at the same position in the row above
     */
    public JoinerReaderBuilder joinerAbove() throws DataPipeException {
        int row = net.size() - 1;
        List<WorkerWrapper> pipe = net.get(row);
        List<WorkerWrapper> prevPipe = net.get(row - 1);
        int column = pipe.size();
        WorkerWrapper above = column < prevPipe.size() ? prevPipe.get(column) : null;
        WorkerWrapper worker = checkAbove("joinerAbove", row, column, above, "J");
        setJoiner(worker, getLatestWorker(pipe), pipe);
        return this;
    }

    /**
     * Same as {@link #joinerAbove()}
     * @param _a the alignment parameter only available to arrange one worker below above one, so whole structure would become easy to verify.
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException when there is no joiner at the same position in the row above
     */
    public JoinerReaderBuilder joinerAbove(String _a) throws DataPipeException {
        return joinerAbove();
    }

    private void setJoiner(WorkerWrapper worker, WorkerWrapper prevWorker, List<WorkerWrapper> pipe) throws DataPipeException {
        worker.addPrevPipedStream(prevWorker.getNextPipedStream());
        PipedStream pipedStream = new PipedStream();
        worker.addNextPipedStream(pipedStream);
        pipe.add(worker);
        pipedStreams.add(pipedStream);
    }

    /**
     * The method accepts StreamsReader instance and set it as a reader of a pipe.
     * @param reader StreamsReader
     * @return instance of WriterFinisherBuilder, so only writing and finishing related method would be exposed
     */
    public WriterFinisherBuilder reader(StreamsReader reader) {
        List<WorkerWrapper> pipe = getLatestPipe(net);
        WorkerWrapper prevWorker = getLatestWorker(pipe);
        WorkerWrapper worker = new WorkerWrapper(reader);
        setReader(worker, prevWorker, pipe);
        workers.add(worker);
        return this;
    }

    /**
     * The method accepts name of reader and StreamsReaderFI (functional interface) instance to create and set it as a reader of a pipe.
     * @param name of StreamsReader
     * @param readerFI StreamsReaderFI
     * @return instance of WriterFinisherBuilder, so only writing and finishing related method would be exposed
     */
    public WriterFinisherBuilder reader(String name, StreamsReaderFI readerFI) {
        return reader(Util.reader(name, readerFI));
    }

    /**
     * No reader in this row: what the previous worker writes for this row is discarded. No worker and no thread is created.
     * @return instance of WriterFinisherBuilder, so only writing and finishing related method would be exposed
     */
    public WriterFinisherBuilder noReader() {
        List<WorkerWrapper> pipe = getLatestPipe(net);
        pipedStreams.remove(getLatestWorker(pipe).replaceNextPipedStream(new NullPipe()));
        pipe.add(WorkerWrapper.placeholder(Util.reader(NONE, Util.idleReaderFI)));
        return this;
    }

    /**
     * Same as {@link #noReader()}
     * @param _a the alignment parameter only available to arrange one worker below above one, so whole structure would become easy to verify.
     * @return instance of WriterFinisherBuilder, so only writing and finishing related method would be exposed
     */
    public WriterFinisherBuilder noReader(String _a) {
        return noReader();
    }

    /**
     * The reader of the row above also reads this row: it gets one more input stream.
     * @return instance of WriterFinisherBuilder, so only writing and finishing related method would be exposed
     * @throws DataPipeException when the row above has no reader to reuse
     */
    public WriterFinisherBuilder readerAbove() throws DataPipeException {
        int row = net.size() - 1;
        List<WorkerWrapper> pipe = net.get(row);
        WorkerWrapper worker = checkAbove("readerAbove", row, pipe.size(), getLatestWorker(net.get(row - 1)), "R");
        setReader(worker, getLatestWorker(pipe), pipe);
        return this;
    }

    /**
     * Same as {@link #readerAbove()}
     * @param _a the alignment parameter only available to arrange one worker below above one, so whole structure would become easy to verify.
     * @return instance of WriterFinisherBuilder, so only writing and finishing related method would be exposed
     * @throws DataPipeException when the row above has no reader to reuse
     */
    public WriterFinisherBuilder readerAbove(String _a) throws DataPipeException {
        return readerAbove();
    }

    private void setReader(WorkerWrapper worker, WorkerWrapper prevWorker, List<WorkerWrapper> pipe) {
        worker.addPrevPipedStream(prevWorker.getNextPipedStream());
        pipe.add(worker);
    }

    /**
     * Checks the worker an ...Above() call would reuse
     * @param call name of the builder method, for the message
     * @param row row being built
     * @param column position in that row
     * @param above worker found in the row above, null when that row is too short
     * @param symbol expected kind: W, J or R
     * @return the worker above, when it is a real worker of the expected kind
     * @throws DataPipeException otherwise, saying what was found
     */
    private static WorkerWrapper checkAbove(String call, int row, int column, WorkerWrapper above, String symbol) throws DataPipeException {
        String where = "row " + row + ", position " + column + ": " + call + "() found ";
        if (above == null) {
            throw new DataPipeException(where + "nothing above, row " + (row - 1) + " is shorter");
        }
        if (above.isPlaceholder()) {
            throw new DataPipeException(where + "an empty place above (no" + capitalize(kind(symbol)) + "()), there is no " + kind(symbol) + " to reuse");
        }
        if (!above.symbol().equals(symbol)) {
            throw new DataPipeException(where + kind(above.symbol()) + " \"" + above + "\" above, expected a " + kind(symbol));
        }
        return above;
    }

    private static String kind(String symbol) {
        switch (symbol) {
            case "W":
                return "writer";
            case "J":
                return "joiner";
            case "R":
                return "reader";
            default:
                return "worker";
        }
    }

    private static String capitalize(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static WorkerWrapper getLatestWorker(List<WorkerWrapper> pipe) {
        return pipe.get(pipe.size() - 1);
    }

    private static WorkerWrapper getFirstWorker(List<WorkerWrapper> pipe) {
        return pipe.get(0);
    }

    private List<WorkerWrapper> getLatestPipe(List<List<WorkerWrapper>> net) {
        return net.get(net.size() - 1);
    }

    /**
     * The method return instance of DataPipes so other methods declared in class can be called after the call.
     * @return instance of DataPipes
     */
    public DataPipes done() {
        return this;
    }

    /**
     * Prints the whole network to standard output, so one can verify it end to end before starting streaming.
     * Each line is one row. Each worker is shown with its kind (W writer, J joiner, R reader) and name.
     * An empty place (noWriter, noJoiner, noReader) is shown as {@code (none)}.
     * A worker covering several rows is drawn once, as a box across those rows. Its top row uses
     * {@code in[0]} / {@code out[0]}, the next row {@code in[1]} / {@code out[1]}, and so on.
     * <pre>
     * row 0:  W eu-orders --&gt; +------------+ --&gt; +-------+ --&gt; J gzip    --&gt; R archive
     *                         |            |     | J tee |
     * row 1:  W us-orders --&gt; | J validate | --&gt; +-------+ --&gt; R summary
     *                         |            |
     * row 2:  W (none)    --&gt; +------------+ --&gt; R rejects
     * </pre>
     * @return instance of DataPipes to be called further methods from the class
     */
    public DataPipes displayNet() {
        System.out.println(System.lineSeparator() + renderNet(net) + System.lineSeparator());
        return this;
    }

    /**
     * Draws the net as text: one line per row, and a line between two rows when a box goes on there.
     * A worker covering several rows (always next to each other) is one box at one column.
     * A reader covering rows of different lengths sits at the column of the longest one,
     * and the shorter rows reach it with a longer arrow.
     */
    private static String renderNet(List<List<WorkerWrapper>> net) {
        Map<WorkerWrapper, Integer> firstRow = new HashMap<>();
        Map<WorkerWrapper, Integer> lastRow = new HashMap<>();
        Map<WorkerWrapper, Integer> column = new HashMap<>();
        for (int row = 0; row < net.size(); row++) {
            List<WorkerWrapper> workers = net.get(row);
            for (int position = 0; position < workers.size(); position++) {
                WorkerWrapper worker = workers.get(position);
                firstRow.putIfAbsent(worker, row);
                lastRow.put(worker, row);
                column.merge(worker, position, Math::max);
            }
        }

        int columns = column.values().stream().mapToInt(col -> col + 1).max().orElse(0);
        WorkerWrapper[][] grid = new WorkerWrapper[net.size()][columns];
        for (int row = 0; row < net.size(); row++) {
            for (WorkerWrapper worker : net.get(row)) {
                grid[row][column.get(worker)] = worker;
            }
        }

        Function<WorkerWrapper, Boolean> isBox = worker -> !firstRow.get(worker).equals(lastRow.get(worker));
        int[] widths = IntStream.range(0, columns)
                                .map(col -> column.entrySet().stream()
                                                  .filter(e -> e.getValue() == col)
                                                  .mapToInt(e -> label(e.getKey()).length() + (isBox.apply(e.getKey()) ? 4 : 0))
                                                  .max()
                                                  .orElse(0))
                                .toArray();

        int labelWidth = rowLabel(net.size() - 1).length();

        return IntStream.range(0, Math.max(0, 2 * net.size() - 1))
                        .mapToObj(line -> {
                            int row = line / 2;
                            boolean between = line % 2 == 1;
                            String prefix = between ? " ".repeat(labelWidth) : pad(rowLabel(row), labelWidth);
                            String body = between
                                          ? lineBetween(grid[row], grid[row + 1], widths, firstRow, lastRow, line)
                                          : rowLine(grid[row], widths, firstRow, lastRow, isBox, line);
                            return (prefix + "  " + body).replaceAll("\\s+$", "");
                        })
                        .filter(text -> !text.isBlank())
                        .collect(Collectors.joining(System.lineSeparator()));
    }

    private static String rowLine(WorkerWrapper[] cells, int[] widths, Map<WorkerWrapper, Integer> firstRow,
                                  Map<WorkerWrapper, Integer> lastRow, Function<WorkerWrapper, Boolean> isBox, int line) {
        int last = IntStream.range(0, cells.length).filter(col -> cells[col] != null).max().orElse(-1);
        StringBuilder text = new StringBuilder();
        for (int col = 0; col <= last; col++) {
            if (col > 0) {
                boolean left = cells[col - 1] != null;
                boolean right = cells[col] != null;
                text.append(left ? (right ? " --> " : " ----") : (right ? "---> " : "-----"));
            }
            WorkerWrapper worker = cells[col];
            text.append(worker == null ? "-".repeat(widths[col])
                                       : isBox.apply(worker) ? boxLine(worker, widths[col], firstRow, lastRow, line)
                                                             : pad(label(worker), widths[col]));
        }
        return text.toString();
    }

    private static String lineBetween(WorkerWrapper[] above, WorkerWrapper[] below, int[] widths,
                                      Map<WorkerWrapper, Integer> firstRow, Map<WorkerWrapper, Integer> lastRow, int line) {
        return IntStream.range(0, widths.length)
                        .mapToObj(col -> above[col] != null && above[col] == below[col]
                                         ? boxLine(above[col], widths[col], firstRow, lastRow, line)
                                         : " ".repeat(widths[col]))
                        .collect(Collectors.joining("     "));
    }

    /**
     * One line of a box: its edge on the first and last row, its label on the middle line, sides otherwise
     */
    private static String boxLine(WorkerWrapper worker, int width, Map<WorkerWrapper, Integer> firstRow,
                                  Map<WorkerWrapper, Integer> lastRow, int line) {
        int top = 2 * firstRow.get(worker);
        int bottom = 2 * lastRow.get(worker);
        if (line == top || line == bottom) {
            return "+" + "-".repeat(width - 2) + "+";
        }
        String inside = line == (top + bottom) / 2 ? label(worker) : "";
        int left = (width - 2 - inside.length()) / 2;
        return "|" + pad(" ".repeat(left) + inside, width - 2) + "|";
    }

    private static String label(WorkerWrapper worker) {
        return worker.symbol() + " " + worker;
    }

    private static String rowLabel(int row) {
        return "row " + row + ":";
    }

    private static String pad(String text, int width) {
        return text + " ".repeat(Math.max(0, width - text.length()));
    }

    /**
     * Method to be called to start streaming
     * @throws DataPipeException e
     */
    public void doStream() throws DataPipeException {
        ExecutorService executor = null;
        try {
            executor = Executors.newFixedThreadPool(workers.size());
            doStream(executor);
        } finally {
            if (executor != null) {
                executor.shutdown();
                log.debug("Executor has been shutdown");
            }
        }
    }

    /**
     * Method to be called to start streaming
     * @param executor specific executor can be pass if needed
     * @throws DataPipeException e
     */
    public void doStream(ExecutorService executor) throws DataPipeException {
        try {
            List<CompletableFuture<Void>> futureList = new ArrayList<>();
            List<Exception> exceptions = Collections.synchronizedList(new ArrayList<>());
            for (WorkerWrapper worker : workers) {
                futureList.add(worker.getFuture(executor, exceptions::add));
            }
            CompletableFuture.allOf(futureList.toArray(new CompletableFuture[]{}))
                             .join();

            log.debug("streaming is done");

            if (!exceptions.isEmpty()) {
                DataPipeException exp = new DataPipeException(exceptions.get(0));
                for (int j = 1; j < exceptions.size(); j++) {
                    exp.addSuppressed(exceptions.get(j));
                }
                throw exp;
            }

            log.debug("doStream end");
        } finally {
            closeAllPipedStreams();
            log.debug("all piped streams are closed");
        }
    }

    /**
     * To terminate all streams in case of deadlock
     * @throws DataPipeException e
     */
    public void closeAllPipedStreams() throws DataPipeException {
        for (Pipe pipedStream : pipedStreams) {
            pipedStream.close();
        }
    }
}
