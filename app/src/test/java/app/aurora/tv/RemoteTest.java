package app.aurora.tv;

import static org.junit.Assert.*;

import org.junit.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class RemoteTest {
    private Remote server;
    private Thread thread;
    private String address, pin;
    private int port;
    private final List<String> commands = new ArrayList<>();

    @Before
    public void start() throws Exception {
        server = new Remote(InetAddress.getByName("127.0.0.1"), 0, new byte[] {65}, commands::add);
        thread = new Thread(server::serve);
        thread.start();
        String[] parts = server.connection().split("   ·   ");
        address = parts[0];
        port = new URI(address).getPort();
        pin = parts[1];
    }

    @After
    public void stop() throws Exception {
        server.close();
        thread.join(2000);
        assertFalse(thread.isAlive());
    }

    private int send(String request, String origin, String code) throws Exception {
        try (Socket client = new Socket("127.0.0.1", port)) {
            client.setSoTimeout(2500);
            String header =
                    request
                            + " HTTP/1.1\r\nHost: 127.0.0.1:"
                            + port
                            + "\r\nOrigin: "
                            + origin
                            + "\r\nX-Aurora: "
                            + code
                            + "\r\n\r\n";
            client.getOutputStream().write(header.getBytes(StandardCharsets.US_ASCII));
            BufferedReader reader =
                    new BufferedReader(
                            new InputStreamReader(
                                    client.getInputStream(), StandardCharsets.US_ASCII));
            return Integer.parseInt(reader.readLine().split(" ")[1]);
        }
    }

    @Test
    public void keysRequireLocalOriginAndCode() throws Exception {
        assertTrue(pin.matches("[0-9]{8}"));
        assertEquals(200, send("GET /", "", ""));
        assertEquals(403, send("POST /key/ok", address, ""));
        assertEquals(403, send("POST /key/ok", "http://example.org", pin));
        assertEquals(403, send("POST /key/unlisted", address, pin));
        assertEquals(404, send("GET /key/ok", address, pin));
        assertEquals(0, commands.size());
        assertEquals(200, send("POST /key/ok", address, pin));
        assertEquals("ok", commands.get(0));
    }

    @Test
    public void repeatedMistakesPauseControl() throws Exception {
        for (int i = 0; i < 5; i++) assertEquals(403, send("POST /key/home", address, ""));
        assertEquals(429, send("POST /key/home", address, pin));
        assertTrue(commands.isEmpty());
    }
}
