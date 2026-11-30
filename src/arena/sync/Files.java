package arena.sync;

import arena.net.RequestBody;
import java.io.IOException;

/** The files on the phone, as far as sending them needs. */
public interface Files {
    /**
     * @return the file as a request body, which is read anew for every try, or
     *         null if there is no such file
     */
    RequestBody body(String url) throws IOException;
}
