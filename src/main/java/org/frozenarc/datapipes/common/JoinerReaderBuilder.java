package org.frozenarc.datapipes.common;

import org.frozenarc.datapipes.DataPipeException;
import org.frozenarc.datapipes.joiner.StreamsJoiner;
import org.frozenarc.datapipes.joiner.StreamsJoinerFI;

/**
 * Date: 27-12-2024 18:56
 * Author: manan
 * Declares all methods which could be used for joining and reading
 */
public interface JoinerReaderBuilder extends JoinerReaderFirstPipeBuilder {

    /**
     * The method accepts StreamsJoiner instance and set it as a joiner of a pipe.
     * @param joiner StreamsJoiner
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException e
     */
    JoinerReaderBuilder joiner(StreamsJoiner joiner) throws DataPipeException;

    /**
     * The method accepts name of joiner and StreamsJoinerFI (functional interface) instance to create and set it as a joiner of a pipe.
     * @param name of StreamsJoiner
     * @param joinerFI StreamsJoinerFI
     * @return instance of JoinerReaderBuilder, so only joining and reading related method would be exposed
     * @throws DataPipeException e
     */
    JoinerReaderBuilder joiner(String name, StreamsJoinerFI joinerFI) throws DataPipeException;

    /**
     * No joiner in this row: what the previous worker writes for this row is discarded, the next worker reads an empty stream.
     * No worker and no thread is created.
     * @return instance of JoinerReaderBuilder
     */
    JoinerReaderBuilder noJoiner();

    /**
     * Same as noJoiner()
     * @param _a the alignment parameter only available to arrange one worker below above one
     * @return instance of JoinerReaderBuilder
     */
    JoinerReaderBuilder noJoiner(String _a);

    /**
     * The joiner at the same position in the row above also joins this row: it gets one more input and one more output stream.
     * @return instance of JoinerReaderBuilder
     * @throws DataPipeException when there is no joiner at the same position in the row above
     */
    JoinerReaderBuilder joinerAbove() throws DataPipeException;

    /**
     * Same as joinerAbove()
     * @param _a the alignment parameter only available to arrange one worker below above one
     * @return instance of JoinerReaderBuilder
     * @throws DataPipeException when there is no joiner at the same position in the row above
     */
    JoinerReaderBuilder joinerAbove(String _a) throws DataPipeException;

    /**
     * No reader in this row: what the previous worker writes for this row is discarded. No worker and no thread is created.
     * @return instance of WriterFinisherBuilder
     */
    WriterFinisherBuilder noReader();

    /**
     * Same as noReader()
     * @param _a the alignment parameter only available to arrange one worker below above one
     * @return instance of WriterFinisherBuilder
     */
    WriterFinisherBuilder noReader(String _a);

    /**
     * The reader of the row above also reads this row: it gets one more input stream.
     * @return instance of WriterFinisherBuilder
     * @throws DataPipeException when the row above has no reader to reuse
     */
    WriterFinisherBuilder readerAbove() throws DataPipeException;

    /**
     * Same as readerAbove()
     * @param _a the alignment parameter only available to arrange one worker below above one
     * @return instance of WriterFinisherBuilder
     * @throws DataPipeException when the row above has no reader to reuse
     */
    WriterFinisherBuilder readerAbove(String _a) throws DataPipeException;
}
