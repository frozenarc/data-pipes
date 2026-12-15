package org.frozenarc.datapipes;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * One connection between two neighbour workers of a row.
 */
interface Pipe {

    InputStream getInputStream();

    OutputStream getOutputStream();

    void closeAfterWrite(boolean error);

    void closeAfterRead(boolean error);

    void close() throws DataPipeException;
}
