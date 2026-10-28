package com.jobassistant.modules.profile.repository;

import com.jobassistant.modules.profile.api.PdfOriginal;
import com.jobassistant.modules.profile.api.ProfileOwner;
import java.util.List;
import java.util.Optional;

public interface PdfOriginalRepository {
    void store(ProfileOwner owner, PdfOriginal original, byte[] content);
    List<PdfOriginal> list(ProfileOwner owner);
    Optional<byte[]> read(ProfileOwner owner, String importId);
    boolean delete(ProfileOwner owner, String importId);
    void deleteAll(ProfileOwner owner);
    void moveGuestOriginals(String guestId, String userId);
    default void store(String userId, PdfOriginal original, byte[] content) { store(ProfileOwner.user(userId), original, content); }
    default List<PdfOriginal> list(String userId) { return list(ProfileOwner.user(userId)); }
    default Optional<byte[]> read(String userId, String importId) { return read(ProfileOwner.user(userId), importId); }
    default boolean delete(String userId, String importId) { return delete(ProfileOwner.user(userId), importId); }
    default void deleteAll(String userId) { deleteAll(ProfileOwner.user(userId)); }
}
