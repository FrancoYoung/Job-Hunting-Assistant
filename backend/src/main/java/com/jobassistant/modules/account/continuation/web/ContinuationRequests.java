package com.jobassistant.modules.account.continuation.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import tools.jackson.databind.JsonNode;

/** Explicit setters reject identity injection and unknown fields regardless of the global Jackson configuration. */
public final class ContinuationRequests {
    private ContinuationRequests() { }
    public static class Strict {
        @JsonAnySetter public void rejectUnknown(String name,Object value) { throw new IllegalArgumentException("Unsupported continuation field"); }
        @Override public String toString() { return "ContinuationRequest[redacted]"; }
    }
    public static final class Create extends Strict {
        private String routeName,action,draftId,draftRevision,targetId,targetRevision;
        public String getRouteName(){return routeName;} public void setRouteName(String v){routeName=v;}
        public String getAction(){return action;} public void setAction(String v){action=v;}
        public String getDraftId(){return draftId;} public void setDraftId(String v){draftId=v;}
        public String getDraftRevision(){return draftRevision;} public void setDraftRevision(String v){draftRevision=v;}
        public String getTargetId(){return targetId;} public void setTargetId(String v){targetId=v;}
        public String getTargetRevision(){return targetRevision;} public void setTargetRevision(String v){targetRevision=v;}
    }
    public static final class Apply extends Strict {
        private String inspectionId,resolutionToken;
        public String getInspectionId(){return inspectionId;} public void setInspectionId(String v){inspectionId=v;}
        public String getResolutionToken(){return resolutionToken;} public void setResolutionToken(String v){resolutionToken=v;}
    }
    public static class Version extends Strict {
        private Long expectedVersion;
        public Long getExpectedVersion(){return expectedVersion;}
        @JsonSetter("expectedVersion") public void readExpectedVersion(JsonNode value) {
            if(value==null||value.isNull()){expectedVersion=null;return;}
            if(!value.isIntegralNumber()||!value.canConvertToLong()) throw new IllegalArgumentException("Context version must be an integer");
            expectedVersion=value.asLong();
        }
    }
    public static final class UpdateTarget extends Version {
        private String targetId,targetRevision;
        public String getTargetId(){return targetId;} public void setTargetId(String v){targetId=v;}
        public String getTargetRevision(){return targetRevision;} public void setTargetRevision(String v){targetRevision=v;}
    }
}
