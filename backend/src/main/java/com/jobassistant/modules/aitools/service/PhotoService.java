package com.jobassistant.modules.aitools.service;

import com.jobassistant.modules.aitools.api.PhotoAsset;
import com.jobassistant.modules.aitools.api.PhotoAsset.Variant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/** Local demo storage only. All reads/mutations require a server-issued owner. */
@Service
@Profile("local | mysql | account-test")
public class PhotoService {
    @org.springframework.beans.factory.annotation.Autowired private AiToolsAccountAccess publication;
    @FunctionalInterface private interface IoAction<T> { T run() throws IOException; }
    private <T> T publish(String owner, IoAction<T> action) throws IOException {
        if (publication == null) return action.run(); // Direct-constructor unit tests; Spring always injects the account gate.
        try { return publication.publish(owner, () -> { try { return action.run(); } catch (IOException e) { throw new java.io.UncheckedIOException(e); } }); }
        catch (java.io.UncheckedIOException e) { throw e.getCause(); }
    }
    public static final int MAX_UPLOAD = 8 * 1024 * 1024;
    private final Path root;
    private final HivisionPhotoClient client;

    public PhotoService(HivisionPhotoClient client,
            @Value("${photo.storage-directory:storage/ai-tools/photos}") String directory) throws IOException {
        this.client = client;
        this.root = Path.of(directory).toAbsolutePath().normalize();
        Files.createDirectories(root);
        purgeExpired();
    }

    public boolean available() { return client.available(); }
    public boolean formalAvailable() { return client.formalAvailable(); }

    public synchronized tools.jackson.databind.JsonNode prepareEditor(String owner, String id) throws IOException {
        owned(owner, id);
        return client.prepareEditor(editorOriginal(id));
    }

    private byte[] editorOriginal(String id) throws IOException {
        Path source = folder(id).resolve("original.jpg");
        if (!Files.exists(source)) throw new PhotoException(409, "ORIGINAL_DELETED", "原图已删除，无法继续编辑，请重新上传。");
        return Files.readAllBytes(source);
    }

    public synchronized PhotoAsset renderEditor(String owner, String id, com.jobassistant.modules.aitools.api.PhotoEdit edit) throws IOException {
        Properties data = owned(owner, id);
        if (edit == null || !edit.valid()) throw new PhotoException(400, "INVALID_EDITOR", "分割、正装或裁切参数无效。");
        byte[] output = client.renderEditor(editorOriginal(id), edit);
        BufferedImage image = readImage(output);
        int width = edit.size().equals("one-inch") ? 295 : 413;
        int height = edit.size().equals("one-inch") ? 413 : 579;
        if (image.getWidth() != width || image.getHeight() != height) throw new PhotoException(502, "INVALID_MODEL_RESPONSE", "返回照片尺寸不正确，已有结果已保留。");
        return publish(owner, () -> {
            Path directory = folder(id);
            Files.write(directory.resolve("preview.tmp"), output);
            Files.move(directory.resolve("preview.tmp"), directory.resolve("preview.png"), StandardCopyOption.REPLACE_EXISTING);
            setVariant(data, "preview", new Variant(width, height, edit.background(), 0, edit.outfit(), (int)Math.round(edit.scale()), (int)Math.round(edit.x()), (int)Math.round(edit.y())));
            write(directory, data);
            return view(id, data);
        });
    }

    public synchronized PhotoAsset upload(String owner, byte[] bytes) throws IOException {
        purgeExpired();
        if (list(owner).size() >= 20) {
            throw new PhotoException(429, "PHOTO_LIMIT", "当前会话最多保留 20 组照片，请先删除不需要的记录。");
        }
        if (bytes.length == 0 || bytes.length > MAX_UPLOAD) {
            throw new PhotoException(413, "IMAGE_TOO_LARGE", "请选择不超过 8 MB 的 JPG 或 PNG 照片。");
        }
        BufferedImage decoded = readImage(bytes);
        double scale = Math.min(1.0, 2000.0 / Math.max(decoded.getWidth(), decoded.getHeight()));
        BufferedImage clean = new BufferedImage((int)(decoded.getWidth() * scale),
            (int)(decoded.getHeight() * scale), BufferedImage.TYPE_INT_RGB);
        var graphics = clean.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, clean.getWidth(), clean.getHeight());
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(decoded, 0, 0, clean.getWidth(), clean.getHeight(), null);
        } finally { graphics.dispose(); }
        var normalized = new ByteArrayOutputStream();
        ImageIO.write(clean, "jpg", normalized);
        String id = UUID.randomUUID().toString();
        Path directory = folder(id);
        return publish(owner, () -> {
        Files.createDirectory(directory);
        try {
            Files.write(directory.resolve("original.jpg"), normalized.toByteArray());
            Properties data = new Properties();
            data.setProperty("owner", owner);
            data.setProperty("createdAt", Instant.now().toString());
            write(directory, data);
            return view(id, data);
        } catch (IOException e) {
            removeFiles(directory);
            throw e;
        }
        });
    }

    public synchronized List<PhotoAsset> list(String owner) throws IOException {
        List<PhotoAsset> results = new ArrayList<>();
        try (var folders = Files.list(root)) {
            for (Path directory : folders.filter(Files::isDirectory).toList()) {
                if (!Files.exists(directory.resolve("metadata.properties"))) continue;
                Properties data = read(directory);
                if (owner.equals(data.getProperty("owner"))) results.add(view(directory.getFileName().toString(), data));
            }
        }
        results.sort(Comparator.comparing(PhotoAsset::createdAt).reversed());
        return results;
    }

    public synchronized PhotoAsset generate(String owner, String id, String size, String background, int beauty) throws IOException {
        return generate(owner, id, size, background, beauty, "none", 100, 0, 0);
    }

    public synchronized PhotoAsset generate(String owner, String id, String size, String background, int beauty,
            String outfit, int outfitScale, int outfitX, int outfitY) throws IOException {
        Properties data = owned(owner, id);
        int width, height;
        switch (size) {
            case "one-inch" -> { width = 295; height = 413; }
            case "two-inch" -> { width = 413; height = 579; }
            default -> throw new PhotoException(400, "INVALID_OPTIONS", "请选择一寸或二寸规格。");
        }
        if (!List.of("FFFFFF", "438EDB", "D93025").contains(background) || beauty < 0 || beauty > 3) {
            throw new PhotoException(400, "INVALID_OPTIONS", "背景或美颜参数无效。");
        }
        if (outfit == null) outfit = "none";
        if (!List.of("none", "dark-suit", "gray-suit").contains(outfit) || outfitScale < 80 || outfitScale > 120
                || outfitX < -8 || outfitX > 8 || outfitY < -8 || outfitY > 8) {
            throw new PhotoException(400, "INVALID_OUTFIT", "换装样式或位置参数无效。");
        }
        Path directory = folder(id);
        if (!Files.exists(directory.resolve("original.jpg"))) {
            throw new PhotoException(409, "ORIGINAL_DELETED", "原图已删除，请重新上传后生成。");
        }
        byte[] original = Files.readAllBytes(directory.resolve("original.jpg"));
        byte[] output = outfit.equals("none") ? client.generate(original, width, height, background, beauty)
            : client.generateFormal(original, width, height, background, beauty, outfit, outfitScale, outfitX, outfitY);
        BufferedImage image = readImage(output);
        if (image.getWidth() != width || image.getHeight() != height) {
            throw new PhotoException(502, "INVALID_MODEL_RESPONSE", "返回照片尺寸不正确，原有结果已保留。");
        }
        // Replace the preview only after a successful inference. Saved output stays intact.
        final var generated = new Variant(width, height, background, beauty, outfit, outfitScale, outfitX, outfitY);
        return publish(data.getProperty("owner"), () -> {
        Path staging = directory.resolve("preview.tmp");
        Files.write(staging, output);
        Files.move(staging, directory.resolve("preview.png"), StandardCopyOption.REPLACE_EXISTING);
        setVariant(data, "preview", generated);
        write(directory, data);
        return view(id, data);
        });
    }

    public synchronized PhotoAsset save(String owner, String id) throws IOException {
        Properties data = owned(owner, id);
        Path directory = folder(id);
        Variant preview = variant(data, "preview");
        if (preview == null || !Files.exists(directory.resolve("preview.png"))) {
            throw new PhotoException(409, "NO_PREVIEW", "请先生成并预览照片。");
        }
        return publish(data.getProperty("owner"), () -> {
        Files.copy(directory.resolve("preview.png"), directory.resolve("saved.png"), StandardCopyOption.REPLACE_EXISTING);
        setVariant(data, "saved", preview);
        write(directory, data);
        return view(id, data);
        });
    }

    public synchronized PhotoAsset deleteOriginal(String owner, String id) throws IOException {
        Properties data = owned(owner, id);
        return publish(owner, () -> {
            Files.deleteIfExists(folder(id).resolve("original.jpg"));
            return view(id, data);
        });
    }

    public synchronized void delete(String owner, String id) throws IOException {
        owned(owner, id);
        publish(owner, () -> {
            removeFiles(folder(id));
            return null;
        });
    }

    public synchronized void deleteOwner(String owner) throws IOException {
        try (var folders = Files.list(root)) {
            for (Path directory : folders.filter(Files::isDirectory).toList()) {
                if (!Files.exists(directory.resolve("metadata.properties"))) continue;
                Properties data = read(directory);
                if (owner.equals(data.getProperty("owner"))) removeFiles(directory);
            }
        }
    }

    public synchronized byte[] image(String owner, String id, String kind) throws IOException {
        owned(owner, id);
        if (!List.of("original", "preview", "saved").contains(kind)) throw notFound();
        Path file = folder(id).resolve(kind.equals("original") ? "original.jpg" : kind + ".png");
        if (!Files.exists(file)) throw notFound();
        return Files.readAllBytes(file);
    }

    private PhotoAsset view(String id, Properties data) {
        return new PhotoAsset(id, data.getProperty("createdAt"), Files.exists(folder(id).resolve("original.jpg")),
            variant(data, "preview"), variant(data, "saved"));
    }

    private Properties owned(String owner, String id) throws IOException {
        Path directory = folder(id);
        if (!Files.exists(directory.resolve("metadata.properties"))) throw notFound();
        Properties data = read(directory);
        if (!owner.equals(data.getProperty("owner"))) throw notFound();
        return data;
    }

    private Path folder(String id) {
        try {
            if (!UUID.fromString(id).toString().equals(id)) throw notFound();
        } catch (IllegalArgumentException e) { throw notFound(); }
        return root.resolve(id);
    }

    private static PhotoException notFound() { return new PhotoException(404, "PHOTO_NOT_FOUND", "照片不存在或当前会话无权访问。"); }

    private static BufferedImage readImage(byte[] bytes) throws IOException {
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new PhotoException(400, "INVALID_IMAGE", "图片无法读取，请使用有效的 JPG 或 PNG 文件。");
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("JPEG") && !format.equalsIgnoreCase("PNG")) {
                    throw new PhotoException(400, "INVALID_IMAGE", "仅支持 JPG 和 PNG 照片。");
                }
                reader.setInput(input);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 100 || height < 100 || width > 6000 || height > 6000 || (long)width * height > 12_000_000) {
                    throw new PhotoException(400, "INVALID_IMAGE_SIZE", "照片至少 100×100 像素，最多 1200 万像素，单边不超过 6000 像素。");
                }
                return reader.read(0);
            } finally { reader.dispose(); }
        } catch (PhotoException e) { throw e; }
        catch (IOException | RuntimeException e) {
            throw new PhotoException(400, "INVALID_IMAGE", "图片损坏或无法读取，请重新选择照片。");
        }
    }

    private static Properties read(Path directory) throws IOException {
        Properties data = new Properties();
        try (var input = Files.newInputStream(directory.resolve("metadata.properties"))) { data.load(input); }
        return data;
    }

    private static void write(Path directory, Properties data) throws IOException {
        Path staging = directory.resolve("metadata.tmp");
        try (var output = Files.newOutputStream(staging)) { data.store(output, "Local photo metadata; private"); }
        Files.move(staging, directory.resolve("metadata.properties"), StandardCopyOption.REPLACE_EXISTING);
    }

    private static Variant variant(Properties data, String prefix) {
        if (!data.containsKey(prefix + ".width")) return null;
        return new Variant(Integer.parseInt(data.getProperty(prefix + ".width")), Integer.parseInt(data.getProperty(prefix + ".height")),
            data.getProperty(prefix + ".background"), Integer.parseInt(data.getProperty(prefix + ".beauty")),
            data.getProperty(prefix + ".outfit", "none"), Integer.parseInt(data.getProperty(prefix + ".outfitScale", "100")),
            Integer.parseInt(data.getProperty(prefix + ".outfitX", "0")), Integer.parseInt(data.getProperty(prefix + ".outfitY", "0")));
    }

    private static void setVariant(Properties data, String prefix, Variant value) {
        data.setProperty(prefix + ".width", Integer.toString(value.width()));
        data.setProperty(prefix + ".height", Integer.toString(value.height()));
        data.setProperty(prefix + ".background", value.background());
        data.setProperty(prefix + ".beauty", Integer.toString(value.beauty()));
        data.setProperty(prefix + ".outfit", value.outfit());
        data.setProperty(prefix + ".outfitScale", Integer.toString(value.outfitScale()));
        data.setProperty(prefix + ".outfitX", Integer.toString(value.outfitX()));
        data.setProperty(prefix + ".outfitY", Integer.toString(value.outfitY()));
    }

    private void purgeExpired() throws IOException {
        try (var folders = Files.list(root)) {
            for (Path directory : folders.filter(Files::isDirectory).toList()) {
                Path metadata = directory.resolve("metadata.properties");
                if (Files.exists(metadata) && !Files.exists(directory.resolve("saved.png"))
                        && Instant.parse(read(directory).getProperty("createdAt"))
                        .isBefore(Instant.now().minus(Duration.ofHours(24)))) removeFiles(directory);
            }
        }
    }

    private static void removeFiles(Path directory) throws IOException {
        // Fixed owned filenames only: never delete a path supplied by a browser.
        for (String name : List.of("original.jpg", "preview.png", "saved.png", "preview.tmp", "metadata.tmp", "metadata.properties")) {
            Files.deleteIfExists(directory.resolve(name));
        }
        Files.deleteIfExists(directory);
    }
}
