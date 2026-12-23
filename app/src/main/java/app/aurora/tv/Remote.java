package app.aurora.tv;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

final class Remote implements Closeable {
    interface Commands {
        boolean send(String key);
    }

    /** Заметки и события: отдать текущие и сохранить присланные с телефона. */
    interface Store {
        /** Постоянный код для приложения «Аврора · Заметки» на телефоне. */
        String appKey();

        String load();

        boolean save(String body);

        /** Копия настроек для телефона. */
        default String settings() {
            return "{}";
        }

        default boolean settings(String body) {
            return false;
        }
    }

    // 200 заметок по 120 русских букв с запасом
    private static final int LIMIT = 131_072;

    private static final List<String> KEYS =
            Arrays.asList(
                    "up", "down", "left", "right", "ok", "menu", "home", "apps", "back", "youtube",
                    "usb", "xbox");
    private final String code =
            String.format(Locale.ROOT, "%08d", new SecureRandom().nextInt(100_000_000));
    private final Commands commands;
    private final Store store;
    private final byte[] page;
    private final ServerSocket server;
    private final String host;
    private int errors;
    private long blockedUntil;
    private volatile Socket current;

    Remote(InetAddress address, int port, byte[] page, Commands commands) throws IOException {
        this(address, port, page, commands, null);
    }

    Remote(InetAddress address, int port, byte[] page, Commands commands, Store store) throws IOException {
        this.page = page;
        this.commands = commands;
        this.store = store;
        server = new ServerSocket(port, 4, address);
        host = address.getHostAddress() + ":" + server.getLocalPort();
    }

    String connection() {
        return "http://" + host + "   ·   " + code;
    }

    void serve() {
        while (!server.isClosed()) {
            try (Socket client = server.accept()) {
                current = client;
                if (server.isClosed()) break;
                client.setSoTimeout(1800);
                handle(client.getInputStream(), client.getOutputStream());
            } catch (IOException ignored) {
                // A disconnected or slow client must not stop other requests.
            } finally {
                current = null;
            }
        }
    }

    private void handle(InputStream input, OutputStream output) throws IOException {
        int n = 0;
        long start = System.nanoTime();
        byte[] header = new byte[4096];
        do {
            int value = input.read();
            if (value < 0 || n >= header.length || System.nanoTime() - start > 3_000_000_000L)
                return;
            header[n++] = (byte) value;
        } while (n < 4
                || header[n - 4] != 13
                || header[n - 3] != 10
                || header[n - 2] != 13
                || header[n - 1] != 10);
        String[] lines = new String(header, 0, n, StandardCharsets.US_ASCII).split("\r\n");
        if (lines.length == 0) return;
        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon <= 0) return;
            headers.put(
                    lines[i].substring(0, colon).toLowerCase(Locale.ROOT),
                    lines[i].substring(colon + 1).trim());
        }
        int status = 404;
        byte[] body = new byte[0];
        String type = "text/html";
        if (!host.equals(headers.get("host"))) status = 403;
        else if (store != null && lines[0].equals("POST /planner/get HTTP/1.1")) {
            status = check(headers);
            if (status == 200) {
                body = store.load().getBytes(StandardCharsets.UTF_8);
                type = "application/json";
            }
        } else if (store != null && lines[0].equals("POST /settings/get HTTP/1.1")) {
            status = check(headers);
            if (status == 200) {
                body = store.settings().getBytes(StandardCharsets.UTF_8);
                type = "application/json";
            }
        } else if (store != null
                && (lines[0].equals("POST /planner/set HTTP/1.1")
                        || lines[0].equals("POST /settings/set HTTP/1.1"))) {
            int length;
            try {
                length = Integer.parseInt(headers.getOrDefault("content-length", "-1"));
            } catch (NumberFormatException e) {
                length = -1;
            }
            status = check(headers);
            if (status == 200 && (length < 0 || length > LIMIT)) status = 413;
            if (status == 200) {
                byte[] data = new byte[length];
                int read = 0;
                while (read < length) {
                    int got = input.read(data, read, length - read);
                    if (got < 0 || System.nanoTime() - start > 4_000_000_000L) return;
                    read += got;
                }
                String text = new String(data, StandardCharsets.UTF_8);
                boolean done = lines[0].contains("/planner/") ? store.save(text) : store.settings(text);
                status = done ? 200 : 400;
            }
        } else if (lines[0].equals("GET / HTTP/1.1")) {
            status = 200;
            body = page;
        } else if (lines[0].matches("POST /key/[a-z]+ HTTP/1\\.1")) {
            String key = lines[0].substring(10, lines[0].lastIndexOf(' '));
            status = authorize(headers, key);
        }
        String response =
                "HTTP/1.1 "
                        + status
                        + " Result\r\n"
                        + "Content-Type: " + type + "; charset=utf-8\r\n"
                        + "Cache-Control: no-store\r\n"
                        + "X-Frame-Options: DENY\r\n"
                        + "Content-Security-Policy: default-src 'self'; style-src 'unsafe-inline';"
                        + " script-src 'unsafe-inline'; frame-ancestors 'none'\r\n"
                        + "Connection: close\r\n"
                        + "Content-Length: "
                        + body.length
                        + "\r\n\r\n";
        output.write(response.getBytes(StandardCharsets.US_ASCII));
        output.write(body);
        output.flush();
    }

    private int authorize(Map<String, String> headers, String key) {
        if (!KEYS.contains(key)) return 403;
        int status = check(headers);
        return status != 200 ? status : commands.send(key) ? 200 : 409;
    }

    /** Свой сайт и верный код; после 5 ошибок — минута паузы. */
    private int check(Map<String, String> headers) {
        String origin = headers.get("origin");
        // Браузер всегда шлёт Origin; без него приходит только приложение со своим постоянным кодом
        boolean app = origin == null && store != null && headers.containsKey("x-aurora-app");
        if (!app && !("http://" + host).equals(origin)) return 403;
        long now = System.nanoTime();
        if (blockedUntil != 0 && now < blockedUntil) return 429;
        boolean ok = app ? store.appKey().equals(headers.get("x-aurora-app")) : code.equals(headers.get("x-aurora"));
        if (!ok) {
            if (++errors >= 5) {
                blockedUntil = now + 60_000_000_000L;
                errors = 0;
            }
            return 403;
        }
        errors = 0;
        return 200;
    }

    @Override
    public void close() throws IOException {
        server.close();
        Socket socket = current;
        if (socket != null) socket.close();
    }
}
