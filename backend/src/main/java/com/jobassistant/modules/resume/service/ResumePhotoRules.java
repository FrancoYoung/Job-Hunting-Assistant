package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.resume.api.ResumeModels.Photo;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Base64;

/** A version owns a bounded raster, never a URL or a reference into another module's photo storage. */
public final class ResumePhotoRules {
    private ResumePhotoRules() { }
    public static final int MAX_BYTES = 350_000;
    public static int pixels(int mm) { return (int)Math.round(mm * 300.0 / 25.4); }
    public static BufferedImage image(Photo photo) {
        if (photo == null || photo.widthMm() < 20 || photo.widthMm() > 50 || photo.heightMm() < 28 || photo.heightMm() > 70)
            throw ResumeException.invalid("照片尺寸应为宽 20–50 mm、高 28–70 mm。");
        String prefix = "data:image/jpeg;base64,", data = photo.dataUrl();
        if (data == null || !data.startsWith(prefix) || data.length() > prefix.length() + ((MAX_BYTES + 2) / 3) * 4)
            throw ResumeException.invalid("照片应为不超过 350 KB 的 JPEG 图片，请重新上传裁剪。");
        try {
            var bytes = Base64.getDecoder().decode(data.substring(prefix.length()));
            if (bytes.length == 0 || bytes.length > MAX_BYTES) throw ResumeException.invalid("照片文件大小无效。");
            try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) throw ResumeException.invalid("无法读取证件照，请重新上传。");
                var reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    if (!reader.getFormatName().equalsIgnoreCase("JPEG") || reader.getWidth(0) != pixels(photo.widthMm()) || reader.getHeight(0) != pixels(photo.heightMm()))
                        throw ResumeException.invalid("照片像素与所选尺寸不一致，请按 300 DPI 重新裁剪。");
                    return reader.read(0);
                } finally { reader.dispose(); }
            }
        } catch (ResumeException e) { throw e; }
        catch (Exception e) { throw ResumeException.invalid("照片内容无效，请重新上传 JPEG 或 PNG 图片并确认裁剪。"); }
    }
}
