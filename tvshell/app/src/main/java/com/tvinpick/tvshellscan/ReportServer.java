package com.tvinpick.tvshellscan;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

/**
 * Маленький веб-сервер в домашней сети: телефон открывает http://IP-телевизора:порт
 * и видит свежий отчёт целиком. Работает, только пока сканер открыт.
 */
final class ReportServer {
    private final Supplier<String> report;
    private final Runnable onReady;
    private volatile ServerSocket socket;

    ReportServer(Supplier<String> report, Runnable onReady) {
        this.report = report;
        this.onReady = onReady;
    }

    int port() {
        ServerSocket s = socket;
        return s == null ? -1 : s.getLocalPort();
    }

    void start() {
        Thread t = new Thread(this::loop, "report-server");
        t.setDaemon(true);
        t.start();
    }

    void stop() {
        ServerSocket s = socket;
        socket = null;
        if (s != null) try { s.close(); } catch (IOException ignored) {}
    }

    private void loop() {
        for (int p = 8080; p <= 8090 && socket == null; p++) {
            try { socket = new ServerSocket(p); } catch (IOException ignored) {}
        }
        onReady.run();
        ServerSocket s = socket;
        while (s != null && !s.isClosed()) {
            try (Socket client = s.accept()) {
                client.setSoTimeout(5000);
                handle(client);
            } catch (IOException e) {
                if (s.isClosed()) return;
            }
        }
    }

    private void handle(Socket client) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
        String first = in.readLine();
        if (first == null) return;
        String line;
        while ((line = in.readLine()) != null && !line.isEmpty()) { /* пропускаем заголовки */ }
        String[] parts = first.split(" ");
        String path = parts.length > 1 ? parts[1] : "/";

        String text = report.get();
        byte[] body;
        String type, extra = "";
        if (path.startsWith("/report.txt")) {
            body = text.getBytes(StandardCharsets.UTF_8);
            type = "text/plain; charset=utf-8";
            extra = "Content-Disposition: attachment; filename=\"tv_shell_scan.txt\"\r\n";
        } else if (path.equals("/") || path.startsWith("/?")) {
            String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                    + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                    + "<title>Скан для оболочки</title>"
                    + "<style>body{background:#0a0e18;color:#eee;font-family:sans-serif;margin:12px}"
                    + "a{color:#ffd54f;font-size:18px;margin-right:16px}"
                    + "pre{white-space:pre-wrap;word-break:break-all;font-size:12px}</style></head><body>"
                    + "<a href=\"/report.txt\">Скачать .txt</a><a href=\"/\">Обновить</a>"
                    + "<pre>" + escape(text) + "</pre></body></html>";
            body = html.getBytes(StandardCharsets.UTF_8);
            type = "text/html; charset=utf-8";
        } else {
            body = "Not found".getBytes(StandardCharsets.UTF_8);
            OutputStream out = client.getOutputStream();
            out.write(("HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\nContent-Length: " + body.length
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(body);
            out.flush();
            return;
        }
        OutputStream out = client.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\n" + extra + "Connection: close\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
