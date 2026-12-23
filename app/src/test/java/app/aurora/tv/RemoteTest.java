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

    private String raw(String head, String body) throws Exception {
        try (Socket client = new Socket("127.0.0.1", port)) {
            client.setSoTimeout(2500);
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            String header = head + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nX-Aurora-App: 12345678\r\nContent-Length: " + data.length + "\r\n\r\n";
            OutputStream out = client.getOutputStream();
            out.write(header.getBytes(StandardCharsets.US_ASCII));
            out.write(data);
            BufferedReader reader = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder all = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) all.append(line).append('\n');
            return all.toString();
        }
    }

    @Test
    public void phoneAppUsesPermanentKeyWithoutOrigin() throws Exception {
        server.close();
        thread.join(2000);
        String[] saved = {"{}"};
        server = new Remote(InetAddress.getByName("127.0.0.1"), 0, new byte[] {65}, commands::add,
                new Remote.Store() {
                    public String appKey() { return "12345678"; }
                    public String load() { return saved[0]; }
                    public boolean save(String body) { saved[0] = body; return true; }
                    public String settings() { return "{\"aurora\":1}"; }
                    public boolean settings(String body) { return body.equals("{\"aurora\":1}"); }
                });
        thread = new Thread(server::serve);
        thread.start();
        port = new URI(server.connection().split("   ·   ")[0]).getPort();
        assertTrue(raw("POST /planner/set", "{\"notes\":[]}").startsWith("HTTP/1.1 200"));
        assertEquals("{\"notes\":[]}", saved[0]);
        assertTrue(raw("POST /planner/get", "").contains("{\"notes\":[]}"));
        assertTrue(raw("POST /settings/get", "").contains("{\"aurora\":1}"));
        assertTrue(raw("POST /settings/set", "{\"aurora\":1}").startsWith("HTTP/1.1 200"));
        assertTrue(raw("POST /settings/set", "x").startsWith("HTTP/1.1 400"));
        assertEquals("{\"notes\":[]}", saved[0]);
    }
}
