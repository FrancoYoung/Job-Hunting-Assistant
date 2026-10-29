package com.jobassistant.modules.resume.repository;

import com.jobassistant.modules.resume.api.v1.ResumeDocument;
import com.jobassistant.modules.resume.service.render.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository @Profile("mysql")
public class ResumePhotoRepository {
    private final JdbcTemplate jdbc;
    public ResumePhotoRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public byte[] read(String owner,String resume,ResumeDocument.Photo photo){
        if(photo==null)return null;
        var rows=jdbc.query("SELECT png_bytes,width_px,height_px FROM resume_photo_snapshot WHERE owner_user_id=? AND resume_id=? AND asset_id=? AND sha256=?",(r,n)->{
            if(r.getInt("width_px")!=photo.widthPx()||r.getInt("height_px")!=photo.heightPx())throw new RenderException("INVALID_PHOTO");return r.getBytes("png_bytes");},owner,resume,photo.assetId(),photo.sha256());
        if(rows.isEmpty())throw new RenderException("PHOTO_MISSING");byte[] bytes=rows.getFirst();PhotoBytes.validate(photo,bytes);return bytes;
    }
    public void freeze(String owner,String resume,ResumeDocument.Photo photo,byte[] bytes){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Photo freeze requires transaction");
        PhotoBytes.validate(photo,bytes);
        jdbc.update("INSERT IGNORE INTO resume_photo_snapshot(resume_id,owner_user_id,asset_id,sha256,width_px,height_px,png_bytes) VALUES(?,?,?,?,?,?,?)",resume,owner,photo.assetId(),photo.sha256(),photo.widthPx(),photo.heightPx(),bytes);
        read(owner,resume,photo); // Also validates an existing immutable identity; never replace stored bytes.
    }
}
