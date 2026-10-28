package com.jobassistant.modules.aitools.api;

/** Owner E. Preview and saved output are independent of the uploaded original. */
public record PhotoAsset(String id, String createdAt, boolean originalAvailable,
                         Variant preview, Variant saved) {
    public record Variant(int width, int height, String background, int beauty,
                          String outfit, int outfitScale, int outfitX, int outfitY) { }
}
