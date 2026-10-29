package com.jobassistant.modules.resume.api.v1;

import java.util.List;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

/** Proposed E integration. Resolve only the supplied trusted owner; no URLs or mutable file paths. */
public interface ResumePhotoProvider {
    boolean ready();
    List<Choice> list(String ownerUserId);
    Asset read(String ownerUserId,String assetId);
    record Choice(String assetId,String label,String sha256,int widthPx,int heightPx) {
        public Choice { id(assetId,"assetId");text(label,"photo label",80);hash(sha256,"sha256");range(widthPx,32,2048,"widthPx");range(heightPx,32,2048,"heightPx"); }
    }
    /** Bytes must be canonical metadata-free, noninterlaced 8-bit RGB/RGBA PNG. */
    record Asset(String ownerUserId,ResumeDocument.Photo photo,byte[] bytes) {
        public Asset { id(ownerUserId,"owner");required(photo,"photo");required(bytes,"photo bytes");bytes=bytes.clone(); }
        @Override public byte[] bytes(){return bytes.clone();}
    }
}
