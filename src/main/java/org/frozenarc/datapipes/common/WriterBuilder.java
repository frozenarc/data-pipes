package org.frozenarc.datapipes.common;

import org.frozenarc.datapipes.DataPipeException;
import org.frozenarc.datapipes.writer.StreamsWriter;
import org.frozenarc.datapipes.writer.StreamsWriterFI;

/**
 * Date: 27-12-2024 18:53
 * Author: manan
 * Declares all methods which could be used for writing
 */
public interface WriterBuilder extends WriterFirstPipeBuilder {

    /**
     * The method accepts StreamsWriter instance and set it as a writer of a pipe.
     * @param writer StreamsWriter
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException e
     */
    JoinerReaderBuilder writer(StreamsWriter writer) throws DataPipeException;

    /**
     * The method accepts name of writer and StreamsWriterFI (functional interface) instance to create and set it as a writer of a pipe.
     * @param name of StreamsWriter
     * @param writerFI StreamsWriterFI
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException e
     */
    JoinerReaderBuilder writer(String name, StreamsWriterFI writerFI) throws DataPipeException;


    /**
     * No writer in this row: the next worker reads an empty stream for this row. No worker and no thread is created.
     * @return instance of JoinerReaderBuilder
     */
    JoinerReaderBuilder noWriter();

    /**
     * Same as noWriter()
     * @param _a the alignment parameter only available to arrange one worker below above one
     * @return instance of JoinerReaderBuilder
     */
    JoinerReaderBuilder noWriter(String _a);

    /**
     * The writer of the row above also writes this row: it gets one more output stream.
     * @return instance of JoinerReaderBuilder
     * @throws DataPipeException when the row above has no writer to reuse
     */
    JoinerReaderBuilder writerAbove() throws DataPipeException;

    /**
     * Same as writerAbove()
     * @param _a the alignment parameter only available to arrange one worker below above one
     * @return instance of JoinerReaderBuilder
     * @throws DataPipeException when the row above has no writer to reuse
     */
    JoinerReaderBuilder writerAbove(String _a) throws DataPipeException;
}
