package arena.net;

import arena.tls.Transport;

/** Makes a new, unopened Transport for each connection. */
public interface TransportFactory {
    Transport newTransport();
}
