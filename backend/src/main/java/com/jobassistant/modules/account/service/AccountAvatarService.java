package com.jobassistant.modules.account.service;

import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.account.repository.AccountRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;

@Service
public class AccountAvatarService {
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    private final AccountService accounts;
    private final AccountRepository repository;
    private final AccountWriteGuard guard;
    public record Avatar(String image) { }
    public AccountAvatarService(AccountService accounts, AccountRepository repository, AccountWriteGuard guard) {
        this.accounts = accounts; this.repository = repository; this.guard = guard;
    }
    public Avatar read() { return view(repository.findAvatar(accounts.currentUser().userId()).orElse(null)); }
    @Transactional public Avatar upload(byte[] input) {
        String owner = accounts.currentUser().userId();
        byte[] png = normalize(input);
        guard.requireActiveUserForWrite(owner);
        if (repository.updateAvatar(owner, png, Instant.now()) != 1) throw AccountException.unauthenticated();
        return view(png);
    }
    @Transactional public Avatar clear() {
        String owner = accounts.currentUser().userId();
        guard.requireActiveUserForWrite(owner);
        if (repository.updateAvatar(owner, null, Instant.now()) != 1) throw AccountException.unauthenticated();
        return view(null);
    }
    private Avatar view(byte[] png) { return new Avatar(png == null ? null : "data:image/png;base64," + Base64.getEncoder().encodeToString(png)); }
    private byte[] normalize(byte[] input) {
        if (input == null || input.length == 0) throw invalid();
        if (input.length > MAX_BYTES) throw new AccountException(HttpStatus.PAYLOAD_TOO_LARGE, "AVATAR_TOO_LARGE", "头像图片不能超过 2 MB");
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                if (!Set.of("PNG", "JPEG").contains(reader.getFormatName().toUpperCase(java.util.Locale.ROOT))) throw invalid();
                reader.setInput(stream, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 4096 || height > 4096 || (long) width * height > 16_000_000)
                    throw new AccountException(HttpStatus.BAD_REQUEST, "AVATAR_DIMENSIONS", "请使用边长不超过 4096 像素的图片");
                var source = reader.read(0);
                var avatar = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
                var graphics = avatar.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    int side = Math.min(width, height), x = (width - side) / 2, y = (height - side) / 2;
                    graphics.drawImage(source, 0, 0, 256, 256, x, y, x + side, y + side, null);
                } finally { graphics.dispose(); }
                var output = new ByteArrayOutputStream();
                if (!ImageIO.write(avatar, "PNG", output)) throw invalid();
                return output.toByteArray();
            } finally { reader.dispose(); }
        } catch (IOException e) { throw invalid(); }
    }
    private AccountException invalid() { return new AccountException(HttpStatus.BAD_REQUEST, "AVATAR_INVALID", "请选择可正常读取的 PNG 或 JPG 图片"); }
}
