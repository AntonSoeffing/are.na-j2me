package arena.sync;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.net.HttpClient;
import arena.net.HttpStatusException;
import arena.net.UnconfirmedException;
import java.io.IOException;

/**
 * One channel the user wants made. It can be tried again, and never asks for the
 * channel twice without first looking whether it is already there.
 */
public final class ChannelCreation {
    public final String title;
    /** Channel.OPEN, CLOSED or PRIVATE. */
    public final int visibility;
    private final String mark;
    /* The request may have reached Are.na. */
    private boolean maybeSent;

    /** @param mark random, to be stored with the channel and found again */
    public ChannelCreation(String title, int visibility, String mark) {
        this.title = title;
        this.visibility = visibility;
        this.mark = mark;
    }

    /** One try, on the calling thread. */
    public synchronized Channel run(HttpClient http, String token, long userId)
            throws IOException {
        ArenaApi api = new ArenaApi(http, token);
        long user = userId != 0 ? userId : api.me().id;
        if (maybeSent) {
            Channel made = api.findChannel(user, mark);
            if (made != null) {
                return made;
            }
        }
        maybeSent = true;
        try {
            return api.createChannel(title, visibility, mark);
        } catch (UnconfirmedException e) {
            throw e;
        } catch (HttpStatusException e) {
            if (e.status < 500 && e.status != 408) {
                maybeSent = false;
            }
            throw e;
        } catch (IOException e) {
            // Nothing of the request left the phone.
            maybeSent = false;
            throw e;
        }
    }
}
