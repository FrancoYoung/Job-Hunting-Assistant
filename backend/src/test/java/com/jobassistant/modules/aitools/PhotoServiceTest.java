package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.service.HivisionPhotoClient;
import com.jobassistant.modules.aitools.service.PhotoException;
import com.jobassistant.modules.aitools.service.PhotoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PhotoServiceTest {
    @TempDir Path directory;
    HivisionPhotoClient client;
    PhotoService service;
    @BeforeEach void prepare() throws Exception {
        client = mock(HivisionPhotoClient.class);
        service = new PhotoService(client, directory.toString());
        when(client.generate(any(), anyInt(), anyInt(), anyString(), anyInt())).thenAnswer(call ->
            image(call.getArgument(1), call.getArgument(2), Color.BLUE));
    }

    static byte[] image(int width, int height, Color color) throws Exception {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics(); graphics.setColor(color); graphics.fillRect(0, 0, width, height); graphics.dispose();
        var output = new ByteArrayOutputStream(); ImageIO.write(image, "png", output); return output.toByteArray();
    }

    @Test void everyAssetOperationChecksOwnerBeforeAccessingFiles() throws Exception {
        var asset = service.upload("alice", image(500, 600, Color.WHITE));
        assertThat(service.list("bob")).isEmpty();
        assertThatThrownBy(() -> service.image("bob", asset.id(), "original")).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.generate("bob", asset.id(), "one-inch", "FFFFFF", 0)).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.save("bob", asset.id())).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.deleteOriginal("bob", asset.id())).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.delete("bob", asset.id())).isInstanceOf(PhotoException.class);
        assertThat(service.image("alice", asset.id(), "original")).isNotEmpty();
        verifyNoInteractions(client);
    }

    @Test void deletingOriginalPreservesSavedOutputAndPreventsRegeneration() throws Exception {
        var upload = service.upload("alice", image(500, 600, Color.WHITE));
        var preview = service.generate("alice", upload.id(), "one-inch", "438EDB", 1);
        assertThat(preview.saved()).isNull();
        service.save("alice", upload.id());
        byte[] saved = service.image("alice", upload.id(), "saved");
        assertThat(service.deleteOriginal("alice", upload.id()).originalAvailable()).isFalse();
        assertThat(service.image("alice", upload.id(), "saved")).isEqualTo(saved);
        assertThatThrownBy(() -> service.image("alice", upload.id(), "original")).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.generate("alice", upload.id(), "one-inch", "FFFFFF", 0))
            .isInstanceOf(PhotoException.class).hasMessageContaining("原图已删除");
        service.delete("alice", upload.id());
        assertThat(service.list("alice")).isEmpty();
    }

    @Test void newPreviewNeverOverwritesPreviouslySavedResult() throws Exception {
        var upload = service.upload("alice", image(500, 600, Color.WHITE));
        service.generate("alice", upload.id(), "one-inch", "FFFFFF", 0);
        service.save("alice", upload.id());
        var changed = service.generate("alice", upload.id(), "two-inch", "D93025", 3);
        assertThat(changed.preview().width()).isEqualTo(413);
        assertThat(changed.saved().width()).isEqualTo(295);
        assertThat(ImageIO.read(new ByteArrayInputStream(service.image("alice", upload.id(), "saved"))).getWidth()).isEqualTo(295);
    }

    @Test void failedInferenceKeepsOriginalAndLastPreview() throws Exception {
        var upload = service.upload("alice", image(500, 600, Color.WHITE));
        service.generate("alice", upload.id(), "one-inch", "FFFFFF", 0);
        byte[] previous = service.image("alice", upload.id(), "preview");
        doThrow(new PhotoException(504, "MODEL_TIMEOUT", "超时")).when(client)
            .generate(any(), anyInt(), anyInt(), anyString(), anyInt());
        assertThatThrownBy(() -> service.generate("alice", upload.id(), "two-inch", "FFFFFF", 0)).isInstanceOf(PhotoException.class);
        assertThat(service.image("alice", upload.id(), "preview")).isEqualTo(previous);
        assertThat(service.image("alice", upload.id(), "original")).isNotEmpty();
    }

    @Test void rejectsInvalidImagesOptionsAndTraversal() throws Exception {
        assertThatThrownBy(() -> service.upload("alice", "not an image".getBytes())).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.upload("alice", new byte[PhotoService.MAX_UPLOAD + 1])).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.upload("alice", image(90, 90, Color.WHITE))).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.image("alice", "../../outside", "original")).isInstanceOf(PhotoException.class);
        var upload = service.upload("alice", image(500, 600, Color.WHITE));
        assertThatThrownBy(() -> service.generate("alice", upload.id(), "huge", "FFFFFF", 0)).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.generate("alice", upload.id(), "one-inch", "URL", 0)).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.save("alice", upload.id())).isInstanceOf(PhotoException.class);
        verifyNoInteractions(client);
    }

    @Test void suitOptionsAreSavedIndependentlyAndRejectedBeforeCallingModel() throws Exception {
        var asset = service.upload("alice", image(500, 600, Color.WHITE));
        when(client.generateFormal(any(), anyInt(), anyInt(), anyString(), anyInt(), anyString(), anyInt(), anyInt(), anyInt()))
            .thenReturn(image(295, 413, Color.DARK_GRAY));
        var preview = service.generate("alice", asset.id(), "one-inch", "438EDB", 0, "dark-suit", 105, 2, -3);
        assertThat(preview.preview().outfit()).isEqualTo("dark-suit");
        assertThat(preview.preview().outfitY()).isEqualTo(-3);
        service.save("alice", asset.id());
        var plain = service.generate("alice", asset.id(), "one-inch", "FFFFFF", 0);
        assertThat(plain.preview().outfit()).isEqualTo("none");
        assertThat(plain.saved().outfit()).isEqualTo("dark-suit");
        assertThat(service.list("alice").getFirst().saved().outfitScale()).isEqualTo(105);
        assertThatThrownBy(() -> service.generate("bob", asset.id(), "one-inch", "FFFFFF", 0, "dark-suit", 100, 0, 0)).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.generate("alice", asset.id(), "one-inch", "FFFFFF", 0, "../../outside", 100, 0, 0)).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.generate("alice", asset.id(), "one-inch", "FFFFFF", 0, "dark-suit", 1000, 0, 0)).isInstanceOf(PhotoException.class);
        verify(client, times(1)).generateFormal(any(), anyInt(), anyInt(), anyString(), anyInt(), anyString(), anyInt(), anyInt(), anyInt());
    }

    @Test void failedSuitDoesNotReplaceSavedOrPreview() throws Exception {
        var asset = service.upload("alice", image(500, 600, Color.WHITE));
        service.generate("alice", asset.id(), "one-inch", "FFFFFF", 0); service.save("alice", asset.id());
        byte[] previous = service.image("alice", asset.id(), "saved");
        when(client.generateFormal(any(), anyInt(), anyInt(), anyString(), anyInt(), anyString(), anyInt(), anyInt(), anyInt()))
            .thenThrow(new PhotoException(422, "OUTFIT_UNSUITABLE", "颈部被遮挡"));
        assertThatThrownBy(() -> service.generate("alice", asset.id(), "one-inch", "FFFFFF", 0, "gray-suit", 100, 0, 0)).isInstanceOf(PhotoException.class);
        assertThat(service.image("alice", asset.id(), "preview")).isEqualTo(previous);
        assertThat(service.image("alice", asset.id(), "saved")).isEqualTo(previous);
    }

    @Test void editorRebuildsOwnedOriginalAndPreservesSavedOutputOnFailure() throws Exception {
        var asset = service.upload("alice", image(500, 600, Color.WHITE));
        var edit = new com.jobassistant.modules.aitools.api.PhotoEdit("one-inch", "FFFFFF", "dark-suit", 110, 2, -3, 5, 50, 1,
            java.util.List.of(new com.jobassistant.modules.aitools.api.PhotoEdit.Stroke("brush", "erase", 100, 120, 10)),
            new com.jobassistant.modules.aitools.api.PhotoEdit.Crop(0, 0, 300, 420));
        assertThatThrownBy(() -> service.prepareEditor("bob", asset.id())).isInstanceOf(PhotoException.class);
        assertThatThrownBy(() -> service.renderEditor("bob", asset.id(), edit)).isInstanceOf(PhotoException.class);
        verifyNoInteractions(client);
        when(client.renderEditor(any(), eq(edit))).thenReturn(image(295, 413, Color.BLUE));
        service.renderEditor("alice", asset.id(), edit);
        service.save("alice", asset.id());
        byte[] saved = service.image("alice", asset.id(), "saved");
        when(client.renderEditor(any(), eq(edit))).thenThrow(new PhotoException(422, "FACE_PROTECTION_FAILED", "face"));
        assertThatThrownBy(() -> service.renderEditor("alice", asset.id(), edit)).isInstanceOf(PhotoException.class);
        assertThat(service.image("alice", asset.id(), "preview")).isEqualTo(saved);
        assertThat(service.image("alice", asset.id(), "saved")).isEqualTo(saved);
        service.deleteOriginal("alice", asset.id());
        assertThatThrownBy(() -> service.prepareEditor("alice", asset.id())).isInstanceOf(PhotoException.class).hasMessageContaining("原图已删除");
    }

    @Test void editorRejectsOversizedCropAndUnboundedStrokesBeforeModel() throws Exception {
        var asset = service.upload("alice", image(500, 600, Color.WHITE));
        var edit = new com.jobassistant.modules.aitools.api.PhotoEdit("one-inch", "FFFFFF", "dark-suit", 100, 0, 0, 0, 50, 1,
            java.util.List.of(), new com.jobassistant.modules.aitools.api.PhotoEdit.Crop(0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertThatThrownBy(() -> service.renderEditor("alice", asset.id(), edit)).isInstanceOf(PhotoException.class);
        var strokes = java.util.Collections.nCopies(1501, new com.jobassistant.modules.aitools.api.PhotoEdit.Stroke("brush", "erase", 1, 1, 5));
        var excessive = new com.jobassistant.modules.aitools.api.PhotoEdit("one-inch", "FFFFFF", "dark-suit", 100, 0, 0, 0, 50, 1,
            strokes, new com.jobassistant.modules.aitools.api.PhotoEdit.Crop(0, 0, 300, 420));
        assertThatThrownBy(() -> service.renderEditor("alice", asset.id(), excessive)).isInstanceOf(PhotoException.class);
        verifyNoInteractions(client);
    }
}
