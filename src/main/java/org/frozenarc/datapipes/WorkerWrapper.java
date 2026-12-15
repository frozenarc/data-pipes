package org.frozenarc.datapipes;

import org.frozenarc.datapipes.common.StreamProcessException;
import org.frozenarc.datapipes.common.StreamsWorker;
import org.frozenarc.datapipes.joiner.StreamsJoiner;
import org.frozenarc.datapipes.reader.StreamsReader;
import org.frozenarc.datapipes.writer.StreamsWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * Date: 26-12-2024 18:38
 * Author: manan
 */
class WorkerWrapper {

    private static final Logger log = LoggerFactory.getLogger(WorkerWrapper.class);

    private final List<Pipe> prevPipedStreams;
    private final StreamsWorker worker;
    private final List<Pipe> nextPipedStreams;
    private final boolean placeholder;

    WorkerWrapper(StreamsWorker worker) {
        this(worker, false);
    }

    private WorkerWrapper(StreamsWorker worker, boolean placeholder) {
        this.worker = worker;
        this.placeholder = placeholder;
        this.prevPipedStreams = new ArrayList<>();
        this.nextPipedStreams = new ArrayList<>();
    }

    /**
     * An empty place in the grid (noWriter, noJoiner, noReader): shown by displayNet, but never run, so it has no thread
     */
    static WorkerWrapper placeholder(StreamsWorker kind) {
        return new WorkerWrapper(kind, true);
    }

    boolean isPlaceholder() {
        return placeholder;
    }

    void addPrevPipedStream(Pipe pipedStream) {
        prevPipedStreams.add(pipedStream);
    }

    void addNextPipedStream(Pipe pipedStream) {
        nextPipedStreams.add(pipedStream);
    }

    /**
     * Swaps the output of the latest row for another pipe
     * @return the pipe taken out
     */
    Pipe replaceNextPipedStream(Pipe pipedStream) {
        return nextPipedStreams.set(nextPipedStreams.size() - 1, pipedStream);
    }

    void callWorker() throws StreamProcessException {
        InputStream[] inputStreams = getInputStreams();
        OutputStream[] outputStreams = getOutputStreams();
        worker.work(inputStreams, outputStreams);
    }

    private OutputStream[] getOutputStreams() {
        OutputStream[] outputStreams = new OutputStream[nextPipedStreams.size()];
        for (int i = 0; i < nextPipedStreams.size(); i++) {
            outputStreams[i] = nextPipedStreams.get(i).getOutputStream();
        }
        return outputStreams;
    }

    private InputStream[] getInputStreams() {
        InputStream[] inputStreams = new InputStream[prevPipedStreams.size()];
        for (int i = 0; i < prevPipedStreams.size(); i++) {
            inputStreams[i] = prevPipedStreams.get(i).getInputStream();
        }
        return inputStreams;
    }

    Pipe getNextPipedStream() {
        return nextPipedStreams.get(nextPipedStreams.size() - 1);
    }

    CompletableFuture<Void> getFuture(ExecutorService executor, Consumer<StreamProcessException> expConsumer) {
        return CompletableFuture.runAsync(() -> {
                                              boolean error = false;
                                              try {
                                                  log.debug("{}: {}: started ", worker.type(), worker.name());
                                                  callWorker();
                                                  log.debug("{}: {}: done ", worker.type(), worker.name());
                                              } catch (StreamProcessException ex) {
                                                  error = true;
                                                  expConsumer.accept(ex);
                                                  log.error("{}: {}: error ", worker.type(), worker.name(), ex);
                                              } finally {
                                                  for (Pipe ps : prevPipedStreams) {
                                                      ps.closeAfterRead(error);
                                                  }
                                                  for (Pipe ps : nextPipedStreams) {
                                                      ps.closeAfterWrite(error);
                                                  }
                                              }
                                          },
                                          executor);
    }

    public String toString() {
        return worker.name();
    }

    /**
     * Short symbol of the worker kind, used by {@link DataPipes#displayNet()}
     * @return W for writer, J for joiner, R for reader, ? otherwise
     */
    String symbol() {
        if (worker instanceof StreamsWriter) {
            return "W";
        }
        if (worker instanceof StreamsJoiner) {
            return "J";
        }
        if (worker instanceof StreamsReader) {
            return "R";
        }
        return "?";
    }

    List<Pipe> getPrevPipedStreams() {
        return prevPipedStreams;
    }

    List<Pipe> getNextPipedStreams() {
        return nextPipedStreams;
    }

}
