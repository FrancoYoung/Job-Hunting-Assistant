package com.jobassistant.modules.resume.api.v1;
import java.util.List;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;
public final class PhotoModels {
    private PhotoModels(){}
    public record Options(boolean ready,List<ResumePhotoProvider.Choice> items){public Options{items=List.copyOf(items);}}
    public record Apply(String operationId,String expectedVersionId,String expectedRevision,String assetId,String expectedSha256){
        public Apply{id(operationId,"operationId");id(expectedVersionId,"versionId");id(expectedRevision,"revision");id(assetId,"assetId");hash(expectedSha256,"expectedSha256");}
    }
}
