package ru.apkcatalog;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.*;

public class CatalogTest {
    @Test public void providedCatalogHas102DownloadableApps() throws Exception {
        String text = new String(Files.readAllBytes(Paths.get("src/main/assets/catalog.json")), StandardCharsets.UTF_8);
        assertEquals(102, Catalog.parse(text).size());
        assertEquals("https://proke.ru/tv-api/apks/televizo.apk", Catalog.parse(text).get(0).getString("url"));
    }
    @Test public void skipsNonWebDownloadAddresses() throws Exception {
        assertEquals(1, Catalog.parse("[{\"url\":\"file:///private.apk\"},{\"url\":\"https://example.org/app.apk\"},{\"url\":\"javascript:alert(1)\"}]").size());
        assertFalse(Catalog.webUrl("https://user:password@example.org"));
        assertFalse(Catalog.webUrl("https:///"));
    }
    @Test(expected=JSONException.class) public void rejectsHtmlInsteadOfCatalog() throws Exception { Catalog.parse("<html>error</html>"); }
    @Test public void fetchesJsonFromHttpServer() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread responder = new Thread(() -> {
                try (Socket client = server.accept()) {
                    BufferedReader request = new BufferedReader(new InputStreamReader(client.getInputStream()));
                    String line; while ((line = request.readLine()) != null && !line.isEmpty()) {}
                    byte[] body = "[{\"name\":\"Test\",\"url\":\"https://example.org/test.apk\"}]".getBytes(StandardCharsets.UTF_8);
                    client.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    client.getOutputStream().write(body);
                } catch (IOException e) { throw new RuntimeException(e); }
            });
            responder.setDaemon(true); responder.start();
            String body = Catalog.fetch("http://127.0.0.1:" + server.getLocalPort() + "/catalog");
            assertEquals("Test", Catalog.parse(body).get(0).getString("name")); responder.join(2000);
        }
    }
}
