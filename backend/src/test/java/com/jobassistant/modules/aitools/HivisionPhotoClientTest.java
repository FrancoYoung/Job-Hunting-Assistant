package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.HivisionPhotoClient;
import com.jobassistant.modules.aitools.service.PhotoException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.*;

class HivisionPhotoClientTest {
    @Test void suitOutputRequiresExplicitFaceProtectionAndPassesFitParameters() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] output = PhotoServiceTest.image(295, 413, java.awt.Color.DARK_GRAY);
        String encoded = Base64.getEncoder().encodeToString(output);
        var protectedFace = new AtomicBoolean(false);
        server.createContext("/formal_photo", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
            assertThat(request).contains("name=\"outfit\"\r\n\r\ndark-suit", "name=\"outfit_y\"\r\n\r\n-2");
            byte[] body = ("{\"status\":true,\"face_pixels_preserved\":" + protectedFace.get()
                + ",\"image_base64\":\"data:image/png;base64," + encoded + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        try {
            var client = new HivisionPhotoClient(new ObjectMapper(), "http://127.0.0.1:" + server.getAddress().getPort());
            assertThatThrownBy(() -> client.generateFormal(output, 295, 413, "438EDB", 0, "dark-suit", 105, 1, -2)).isInstanceOf(PhotoException.class);
            protectedFace.set(true);
            assertThat(client.generateFormal(output, 295, 413, "438EDB", 0, "dark-suit", 105, 1, -2)).isEqualTo(output);
        } finally { server.stop(0); }
    }
    @Test void acceptsUpstreamDataUrlsAndCompositesOnlyAfterSuccessfulCrop() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] output = PhotoServiceTest.image(295, 413, java.awt.Color.BLUE);
        String base64 = Base64.getEncoder().encodeToString(output);
        var faceMissing = new AtomicBoolean(false);
        var composited = new AtomicBoolean(false);
        server.createContext("/idphoto", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
            assertThat(request).contains("name=\"input_image\"", "name=\"width\"\r\n\r\n295", "name=\"face_align\"\r\n\r\ntrue");
            byte[] response = (faceMissing.get() ? "{\"status\":false}" :
                "{\"status\":true,\"image_base64_standard\":\"data:image/png;base64," + base64 + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.createContext("/add_background", exchange -> {
            composited.set(true); exchange.getRequestBody().readAllBytes();
            byte[] response = ("{\"status\":true,\"image_base64\":\"data:image/png;base64," + base64 + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        try {
            var client = new HivisionPhotoClient(new ObjectMapper(), "http://127.0.0.1:" + server.getAddress().getPort());
            assertThat(client.generate(output, 295, 413, "438EDB", 0)).isEqualTo(output);
            assertThat(composited.get()).isTrue();
            composited.set(false); faceMissing.set(true);
            assertThatThrownBy(() -> client.generate(output, 295, 413, "438EDB", 0)).isInstanceOf(PhotoException.class);
            assertThat(composited.get()).isFalse();
        } finally { server.stop(0); }
    }
}
