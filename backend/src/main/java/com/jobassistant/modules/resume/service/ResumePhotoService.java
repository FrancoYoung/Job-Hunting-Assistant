package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.MutationReceipt;
import com.jobassistant.modules.resume.service.render.*;
import jakarta.annotation.PreDestroy;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service @Profile("mysql")
public class ResumePhotoService {
    private final MysqlResumeService workspace;private final AccountApi accounts;private final ObjectProvider<ResumePhotoProvider> providers;
    private final PhotoCallGate calls=new PhotoCallGate();
    public ResumePhotoService(MysqlResumeService workspace,AccountApi accounts,ObjectProvider<ResumePhotoProvider> providers){this.workspace=workspace;this.accounts=accounts;this.providers=providers;}
    public boolean cancelOwner(String owner){return calls.cancelOwner(owner);}
    public boolean cancelResume(String resume){return calls.cancelResume(resume);}
    private ResumePhotoProvider provider(){
        try{return providers.getIfAvailable();}catch(RuntimeException unavailable){throw failure("PHOTO_DEPENDENCY_NOT_READY");}
    }
    public PhotoModels.Options options(String resumeId){
        workspace.get(resumeId);String owner=accounts.currentUser().userId();
        try(var operation=calls.open(owner,resumeId)){
            var provider=provider();if(provider==null)return new PhotoModels.Options(false,List.of());
            return operation.call(()->{
            if(!provider.ready())return new PhotoModels.Options(false,List.of());var items=provider.list(owner);
            if(items==null||items.size()>100||items.stream().anyMatch(Objects::isNull)||items.stream().map(ResumePhotoProvider.Choice::assetId).distinct().count()!=items.size())throw failure("PHOTO_INVALID");
            return new PhotoModels.Options(true,items);
        },10);}catch(ResumeException unavailable){return new PhotoModels.Options(false,List.of());}
    }
    private ResumePhotoProvider.Asset asset(String owner,String assetId,PhotoCallGate.Operation operation){
        if(assetId==null||!assetId.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}"))throw new IllegalArgumentException("Invalid photo identifier");
        var provider=provider();if(provider==null)throw failure("PHOTO_DEPENDENCY_NOT_READY");
        var asset=operation.call(()->{if(!provider.ready())throw failure("PHOTO_DEPENDENCY_NOT_READY");return provider.read(owner,assetId);},10);
        if(asset==null||!owner.equals(asset.ownerUserId())||!assetId.equals(asset.photo().assetId()))throw ResumeException.missing();
        try{PhotoBytes.validate(asset.photo(),asset.bytes());}catch(RenderException invalid){throw new ResumeException(422,invalid.code(),"照片格式或摘要不合格，未应用到简历");}
        return asset;
    }
    public byte[] preview(String resumeId,String assetId,String expectedSha256){
        if(expectedSha256==null||!expectedSha256.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Invalid photo hash");
        workspace.get(resumeId);String owner=accounts.currentUser().userId();
        try(var operation=calls.open(owner,resumeId)){
            var result=asset(owner,assetId,operation);
            if(!expectedSha256.equals(result.photo().sha256()))throw new ResumeException(409,"PHOTO_CHANGED","照片已更新，请重新选择后预览");
            workspace.get(resumeId);operation.requireActive();return result.bytes();
        }
    }
    public MutationReceipt apply(String resumeId,PhotoModels.Apply request){
        var prior=workspace.photoReceipt(resumeId,request);if(prior!=null)return prior;
        var current=workspace.get(resumeId).content();
        if(current==null)throw new ResumeException(409,"CONTENT_NOT_READY","请先保存正文再应用照片");
        if(!current.versionId().equals(request.expectedVersionId())||!current.revision().equals(request.expectedRevision()))throw ResumeException.conflict();
        String owner=accounts.currentUser().userId();
        try(var operation=calls.open(owner,resumeId)){
            var asset=asset(owner,request.assetId(),operation);operation.requireActive();
            return workspace.applyPhoto(resumeId,request,asset);
        }
    }
    private static ResumeException failure(String code){return new ResumeException(503,code,"照片服务暂不可用，已有内容与照片不受影响");}
    @PreDestroy public void close(){calls.close();}
}
