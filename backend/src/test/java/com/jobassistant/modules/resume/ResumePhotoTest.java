package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.service.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import static org.assertj.core.api.Assertions.*;

class ResumePhotoTest {
    static Photo fixture(int width, int height) throws Exception {
        var image = new BufferedImage(ResumePhotoRules.pixels(width), ResumePhotoRules.pixels(height), BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setColor(new Color(35, 110, 175)); g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.setColor(new Color(235, 160, 60)); g.fillRect(0, 0, image.getWidth() / 2, image.getHeight() / 2);
            g.setColor(Color.WHITE); g.drawString("QA PHOTO", 24, image.getHeight() / 2);
        } finally { g.dispose(); }
        var bytes = new ByteArrayOutputStream(); ImageIO.write(image, "jpeg", bytes);
        return new Photo("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray()), width, height);
    }
    @Test void exactDimensionsAndBoundedJpegContentAreValidated() throws Exception {
        var one = fixture(25, 35); var two = fixture(35, 49); var custom = fixture(50, 70);
        assertThat(ResumePhotoRules.image(one).getWidth()).isEqualTo(295);
        assertThat(ResumePhotoRules.image(two).getHeight()).isEqualTo(579);
        assertThat(ResumePhotoRules.image(custom).getHeight()).isEqualTo(827);
        assertThatThrownBy(() -> ResumePhotoRules.image(new Photo(one.dataUrl(), 35, 49))).isInstanceOf(ResumeException.class);
        assertThatThrownBy(() -> ResumePhotoRules.image(new Photo(one.dataUrl(), 19, 35))).isInstanceOf(ResumeException.class);
        assertThatThrownBy(() -> ResumePhotoRules.image(new Photo("https://example.invalid/private.jpg", 25, 35))).isInstanceOf(ResumeException.class);
        assertThatThrownBy(() -> ResumePhotoRules.image(new Photo("data:image/svg+xml;base64,PHN2Zz4=", 25, 35))).isInstanceOf(ResumeException.class);
        assertThatThrownBy(() -> ResumePhotoRules.image(new Photo("data:image/jpeg;base64,invalid!", 25, 35))).isInstanceOf(ResumeException.class);
        assertThatThrownBy(() -> ResumePhotoRules.image(new Photo("data:image/jpeg;base64," + "A".repeat(500_000), 25, 35))).isInstanceOf(ResumeException.class);
        var png = new ByteArrayOutputStream(); ImageIO.write(ResumePhotoRules.image(one), "png", png);
        assertThatThrownBy(() -> ResumePhotoRules.image(new Photo("data:image/jpeg;base64," + Base64.getEncoder().encodeToString(png.toByteArray()), 25, 35))).isInstanceOf(ResumeException.class);
    }
    @Test void legacyDesignJsonAndReceiptShapeRemainCompatible() throws Exception {
        var mapper = new ObjectMapper();
        var old = "{\"templateId\":\"campus\",\"templateVersion\":1,\"color\":\"#24594b\",\"fontSize\":11,\"lineHeight\":1.6,\"margin\":18}";
        var decoded = mapper.readValue(old, Design.class);
        assertThat(decoded.photo()).isNull(); assertThat(mapper.writeValueAsString(decoded)).isEqualTo(old);
        var photo = fixture(25, 35); var next = new Design("campus-photo", 1, "#24594b", 11, 1.6, 18, photo);
        assertThat(mapper.readValue(mapper.writeValueAsString(next), Design.class)).isEqualTo(next);
        assertThat(ResumeRules.design(next)).isEqualTo(next);
    }
}
