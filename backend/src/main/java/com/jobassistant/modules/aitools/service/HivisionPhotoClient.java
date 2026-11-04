package com.jobassistant.modules.aitools.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Server-to-server adapter. The browser never contacts the model service. */
@Component
public class HivisionPhotoClient {
    private static final int MAX_RESPONSE = 6 * 1024 * 1024;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper mapper;
    private final URI base;

    public HivisionPhotoClient(ObjectMapper mapper,
            @Value("${photo.hivision-url:http://127.0.0.1:8081}") String url) {
        this.mapper = mapper;
        this.base = URI.create(url.replaceAll("/+$", "") + "/");
        if (!"http".equals(base.getScheme()) || !"127.0.0.1".equals(base.getHost())) {
            throw new IllegalArgumentException("Local photo inference must use http://127.0.0.1");
        }
    }

    public boolean available() {
        try {
            var response = http.send(HttpRequest.newBuilder(base.resolve("openapi.json"))
                .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.discarding());
            return response.statusCode() == 200;
        } catch (IOException e) { return false; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    public byte[] generate(byte[] source, int width, int height, String background, int beauty) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("width", Integer.toString(width));
        fields.put("height", Integer.toString(height));
        fields.put("human_matting_model", "modnet_photographic_portrait_matting");
        fields.put("face_detect_model", "mtcnn");
        fields.put("face_align", "true");
        fields.put("hd", "false");
        fields.put("dpi", "300");
        fields.put("whitening_strength", Integer.toString(beauty));
        JsonNode cropped = post("idphoto", source, fields);
        byte[] transparent = decode(cropped, "image_base64_standard");
        JsonNode composited = post("add_background", transparent,
            Map.of("color", background, "dpi", "300", "render", "0"));
        return decode(composited, "image_base64");
    }

    public boolean formalAvailable() {
        try {
            var response = http.send(HttpRequest.newBuilder(base.resolve("formal_photo/capabilities"))
                .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 && mapper.readTree(response.body()).path("ready").asBoolean();
        } catch (IOException | RuntimeException e) { return false; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    public JsonNode prepareEditor(byte[] source) {
        JsonNode layers = post("photo_editor/prepare", source, Map.of()).path("layers");
        if (layers.path("width").asInt() < 100 || layers.path("width").asInt() > 840
            || layers.path("height").asInt() < 100 || layers.path("height").asInt() > 840 || !layers.has("locked")) {
            throw new PhotoException(502, "INVALID_MODEL_RESPONSE", "图像服务未返回有效的分割图层。");
        }
        return layers;
    }

    public byte[] renderEditor(byte[] source, com.jobassistant.modules.aitools.api.PhotoEdit commands) {
        JsonNode response = post("photo_editor/render", source, Map.of("commands", mapper.writeValueAsString(commands)));
        if (!response.path("face_pixels_preserved").asBoolean()) {
            throw new PhotoException(502, "FACE_PROTECTION_FAILED", "面部保护检查未通过，已有照片已保留。");
        }
        return decode(response, "image_base64");
    }

    public byte[] generateFormal(byte[] source, int width, int height, String background, int beauty,
            String outfit, int scale, int x, int y) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("width", Integer.toString(width)); fields.put("height", Integer.toString(height));
        fields.put("color", background); fields.put("whitening_strength", Integer.toString(beauty));
        fields.put("outfit", outfit); fields.put("outfit_scale", Integer.toString(scale));
        fields.put("outfit_x", Integer.toString(x)); fields.put("outfit_y", Integer.toString(y));
        JsonNode response = post("formal_photo", source, fields);
        if (!response.path("face_pixels_preserved").asBoolean()) {
            throw new PhotoException(502, "FACE_PROTECTION_FAILED", "换装服务未通过面部保护检查，原图和已保存结果保留。");
        }
        return decode(response, "image_base64");
    }

    private byte[] decode(JsonNode node, String field) {
        try {
            String value = node.path(field).asText();
            if (value.isBlank()) throw new IllegalArgumentException();
            if (value.startsWith("data:image/")) {
                int comma = value.indexOf(',');
                if (comma < 0 || !value.substring(0, comma).endsWith(";base64")) throw new IllegalArgumentException();
                value = value.substring(comma + 1);
            }
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            throw new PhotoException(502, "INVALID_MODEL_RESPONSE", "图像服务返回了无效图片，请重试。");
        }
    }

    private JsonNode post(String endpoint, byte[] image, Map<String, String> fields) {
        String boundary = "Photo-" + UUID.randomUUID();
        try {
            var body = new ByteArrayOutputStream();
            for (var field : fields.entrySet()) {
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field.getKey()
                    + "\"\r\n\r\n" + field.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"input_image\"; filename=\"photo.png\""
                + "\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(image);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            var request = HttpRequest.newBuilder(base.resolve(endpoint)).timeout(Duration.ofSeconds(60))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var stream = response.body()) {
                byte[] data = stream.readNBytes(MAX_RESPONSE + 1);
                if (response.statusCode() != 200 || data.length > MAX_RESPONSE) {
                    throw new PhotoException(502, "MODEL_FAILED", "图像服务处理失败，请检查照片或稍后重试。");
                }
                JsonNode node = mapper.readTree(data);
                if (!node.path("status").asBoolean()) {
                    switch (node.path("code").asText()) {
                        case "INVALID_EDITOR" -> throw new PhotoException(400, "INVALID_EDITOR", "编辑参数无效，请重新分割后重试。");
                        case "INVALID_CROP" -> throw new PhotoException(400, "INVALID_CROP", "裁切范围必须包含完整面部，请缩小缩放比例或调整裁切位置。");
                        case "FACE_PROTECTION_FAILED" -> throw new PhotoException(422, "FACE_PROTECTION_FAILED", "面部保护检查未通过，原图和已有结果保留。");
                        case "OUTFIT_ASSETS_MISSING" -> throw new PhotoException(503, "OUTFIT_ASSETS_MISSING", "换装模型或素材未准备好，请先运行证件照安装脚本。");
                        case "OUTFIT_UNSUITABLE" -> throw new PhotoException(422, "OUTFIT_UNSUITABLE", "无法可靠衔接领口，请换用面部清晰、露出颈部和双肩的正面照，或维持原服装。");
                        case "INVALID_OUTFIT" -> throw new PhotoException(400, "INVALID_OUTFIT", "换装样式或位置参数无效。");
                        default -> { }
                    }
                    throw new PhotoException(422, "FACE_NOT_FOUND", "请上传仅有一人的清晰正面照片，确保面部完整可见。");
                }
                return node;
            }
        } catch (PhotoException e) { throw e; }
        catch (HttpTimeoutException e) {
            throw new PhotoException(504, "MODEL_TIMEOUT", "处理超时，原图已保留，可以重试。");
        } catch (IOException e) {
            throw new PhotoException(503, "MODEL_UNAVAILABLE", "本地图像服务未就绪，请先启动证件照服务。");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PhotoException(503, "MODEL_INTERRUPTED", "处理已中断，原图已保留。");
        } catch (RuntimeException e) {
            throw new PhotoException(502, "INVALID_MODEL_RESPONSE", "图像服务响应异常，请重试。");
        }
    }
}
