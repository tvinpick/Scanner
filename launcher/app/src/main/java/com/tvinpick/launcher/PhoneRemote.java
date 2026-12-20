package com.tvinpick.launcher;

import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Телефон вместо пульта: маленький веб-сервер в домашней сети.
 * Страница открывается в браузере телефона, команды принимаются только с правильным кодом.
 */
final class PhoneRemote {
    static final int PORT = 8765;

    interface Host {
        /** Вызывается в главном потоке. Возвращает JSON-ответ. */
        String command(String cmd, Map<String, String> q);
    }

    private final Host host;
    private final String page;
    private final String code;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile ServerSocket server;
    private Thread thread;

    PhoneRemote(Host host, String page, String code) {
        this.host = host;
        this.page = page;
        this.code = code;
    }

    boolean running() {
        return server != null;
    }

    void start() {
        if (server != null) return;
        thread = new Thread(() -> {
            try (ServerSocket s = new ServerSocket()) {
                s.setReuseAddress(true); // после смены темы экран перезапускается, порт должен освободиться сразу
                s.bind(new java.net.InetSocketAddress(PORT));
                server = s;
                while (!s.isClosed()) {
                    Socket c = s.accept();
                    c.setSoTimeout(5000);
                    new Thread(() -> serve(c), "remote-client").start();
                }
            } catch (Exception ignored) {
                // порт занят или сервер остановлен
            } finally {
                server = null;
            }
        }, "phone-remote");
        thread.start();
    }

    void stop() {
        ServerSocket s = server;
        server = null;
        if (s != null) try { s.close(); } catch (Exception ignored) {}
    }

    private void serve(Socket c) {
        try (Socket sock = c) {
            BufferedReader in = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
            String line = in.readLine();
            if (line == null) return;
            String[] parts = line.split(" ");
            if (parts.length < 2) return;
            while ((line = in.readLine()) != null && !line.isEmpty()) { /* заголовки не нужны */ }
            String target = parts[1], path = target, query = "";
            int qi = target.indexOf('?');
            if (qi >= 0) { path = target.substring(0, qi); query = target.substring(qi + 1); }
            Map<String, String> q = parse(query);

            OutputStream out = sock.getOutputStream();
            if (path.equals("/") || path.equals("/index.html")) {
                send(out, 200, "text/html; charset=utf-8", page);
                return;
            }
            if (!path.startsWith("/api/")) { send(out, 404, "text/plain", "not found"); return; }
            if (!code.equals(q.get("c"))) { send(out, 403, "application/json", "{\"ok\":false,\"msg\":\"Неверный код\"}"); return; }
            String cmd = path.substring(5);
            String[] res = {"{\"ok\":false,\"msg\":\"ТВ занят, попробуй ещё раз\"}"};
            CountDownLatch done = new CountDownLatch(1);
            ui.post(() -> {
                try { res[0] = host.command(cmd, q); } catch (Exception e) { res[0] = "{\"ok\":false,\"msg\":\"Ошибка\"}"; }
                done.countDown();
            });
            done.await(3, TimeUnit.SECONDS);
            send(out, 200, "application/json; charset=utf-8", res[0]);
        } catch (Exception ignored) {
        }
    }

    private static void send(OutputStream out, int status, String type, String body) throws Exception {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + " OK\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }

    private static Map<String, String> parse(String query) {
        Map<String, String> m = new HashMap<>();
        for (String kv : query.split("&")) {
            if (kv.isEmpty()) continue;
            int e = kv.indexOf('=');
            try {
                String k = URLDecoder.decode(e < 0 ? kv : kv.substring(0, e), "UTF-8");
                String v = e < 0 ? "" : URLDecoder.decode(kv.substring(e + 1), "UTF-8");
                m.put(k, v);
            } catch (Exception ignored) {}
        }
        return m;
    }

    /** Адрес ТВ в домашней сети, например 192.168.1.40. */
    static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    static String json(String s) {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            if (ch == '"' || ch == '\\') b.append('\\').append(ch);
            else if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
            else b.append(ch);
        }
        return b.append('"').toString();
    }
}
