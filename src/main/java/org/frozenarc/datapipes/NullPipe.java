package org.frozenarc.datapipes;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * The pipe next to an empty place (noWriter, noJoiner, noReader): there is no worker and no thread on the other end.
 * Reading gives end of data straight away, writing discards the bytes.
 */
final class NullPipe implements Pipe {

    private final InputStream inputStream = InputStream.nullInputStream();
    private final OutputStream outputStream = OutputStream.nullOutputStream();

    @Override
    public InputStream getInputStream() {
        return inputStream;
    }

    @Override
    public OutputStream getOutputStream() {
        return outputStream;
    }

    @Override
    public void closeAfterWrite(boolean error) {
    }

    @Override
    public void closeAfterRead(boolean error) {
    }

    @Override
    public void close() {
    }
}
