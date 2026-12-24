package app.aurora.notes;

import static org.junit.Assert.*;

import org.junit.Test;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.Collections;

import javax.net.SocketFactory;

public class SyncTest {
    @Test
    public void scanFindsTelevision() throws Exception {
        try (ServerSocket tv = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.77"))) {
            assertEquals(
                    Collections.singletonList("127.0.0.77"),
                    Sync.scan(SocketFactory.getDefault(), "127.0.0.", tv.getLocalPort()));
        }
    }
}
