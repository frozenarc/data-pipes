package org.frozenarc.datapipes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;

/**
 * Date: 01-01-2025 13:24
 * Author: manan
 */
class PipedStream implements Pipe {

    private PipedOutputStream outputStream;
    private PipedInputStream inputStream;

    private static final Logger log = LoggerFactory.getLogger(PipedStream.class);

    PipedStream() throws DataPipeException {
        try {
            inputStream = new PipedInputStream();
            outputStream = new PipedOutputStream(inputStream);
        } catch (IOException ex) {
            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (IOException e) {
                    log.error("Error while closing input stream", e);
                }
            }
            if (outputStream != null) {
                try {
                    outputStream.close();
                } catch (IOException e) {
                    log.error("Error while closing output stream", e);
                }
            }
            throw new DataPipeException(ex);
        }
    }

    @Override
    public void close() throws DataPipeException {
        try {
            outputStream.close();
            inputStream.close();
        } catch (IOException ex) {
            throw new DataPipeException(ex);
        }
    }

    @Override
    public void closeAfterWrite(boolean error) {
        try {
            outputStream.close();
            if (error) {
                inputStream.close();
            }
        } catch (IOException ex) {
            log.error("StreamWriter: Error during closing streams", ex);
        }
    }

    @Override
    public void closeAfterRead(boolean error) {
        try {
            if (error) {
                outputStream.close();
            }
            inputStream.close();
        } catch (IOException ex) {
            log.error("StreamReader: Error during closing streams", ex);
        }
    }

    @Override
    public PipedOutputStream getOutputStream() {
        return outputStream;
    }

    @Override
    public PipedInputStream getInputStream() {
        return inputStream;
    }
}
