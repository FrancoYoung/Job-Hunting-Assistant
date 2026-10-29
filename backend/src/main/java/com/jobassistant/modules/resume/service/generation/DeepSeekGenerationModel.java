package com.jobassistant.modules.resume.service.generation;

import com.jobassistant.modules.resume.api.v1.ContractJson;
import com.jobassistant.modules.resume.service.ResumeException;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** D-owned adapter. Calls are bounded, have no automatic billed retries, and never log input/key/provider bodies. */
@Component
public class DeepSeekGenerationModel implements GenerationModel {
    private final String key, model;
    private final URI endpoint;
    private final Duration timeout;
    private final HttpClient http=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build();
    public DeepSeekGenerationModel(@Value("${resume.generation.api-key:${DEEPSEEK_API_KEY:}}") String key,
            @Value("${resume.generation.model:${DEEPSEEK_MODEL:deepseek-flash}}") String model,
            @Value("${resume.generation.base-url:https://api.deepseek.com}") String base,
            @Value("${resume.generation.timeout-seconds:60}") int seconds) {
        this.key=key.trim();this.model=model.trim();
        endpoint=URI.create(base.replaceAll("/+$","")+"/chat/completions");
        boolean official="https".equals(endpoint.getScheme()) && "api.deepseek.com".equals(endpoint.getHost()) && endpoint.getPort()==-1;
        boolean test="http".equals(endpoint.getScheme()) && "127.0.0.1".equals(endpoint.getHost()) && this.key.equals("resume-test-key");
        if((!official && !test) || endpoint.getUserInfo()!=null || endpoint.getQuery()!=null || endpoint.getFragment()!=null
                || !"/chat/completions".equals(endpoint.getPath()))throw new IllegalArgumentException("Use official DeepSeek HTTPS; loopback requires the fictional test key");
        timeout=Duration.ofSeconds(Math.clamp(seconds,1,60));
    }
    @Override public boolean configured(){return !key.isBlank() && !model.isBlank();}
    @Override public String generate(String system,String input){
        if(!configured())throw error(503,"AI_NOT_CONFIGURED");
        if(input==null || input.getBytes(StandardCharsets.UTF_8).length>96*1024)throw error(422,"INVALID_GENERATION_INPUT");
        CompletableFuture<HttpResponse<byte[]>> pending=null;
        try {
            String body=ContractJson.write(Map.of("model",model,"stream",false,"thinking",Map.of("type","disabled"),
                "response_format",Map.of("type","json_object"),"max_tokens",6000,
                "messages",List.of(Map.of("role","system","content",system),Map.of("role","user","content",input))));
            var request=HttpRequest.newBuilder(endpoint).timeout(timeout).header("Authorization","Bearer "+key)
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            pending=http.sendAsync(request,info->new BoundedBody(512*1024));
            var response=pending.get(timeout.toMillis(),TimeUnit.MILLISECONDS);
            int status=response.statusCode();
            if(status==401 || status==403)throw error(502,"AI_AUTH_FAILED");
            if(status==429)throw error(503,"AI_RATE_LIMITED");
            if(status!=200)throw error(502,"AI_UPSTREAM_FAILED");
            JsonNode json=ContractJson.read(new String(response.body(),StandardCharsets.UTF_8),JsonNode.class);
            var choices=json.path("choices");
            if(!choices.isArray() || choices.size()!=1)throw error(502,"AI_INVALID_RESPONSE");
            var choice=choices.path(0);var content=choice.path("message").path("content");
            if(!"stop".equals(choice.path("finish_reason").asText()) || !content.isString() || content.asText().isBlank()
                    || content.asText().getBytes(StandardCharsets.UTF_8).length>128*1024)throw error(502,"AI_INVALID_RESPONSE");
            return content.asText();
        }catch(TimeoutException timeout){throw error(504,"AI_TIMEOUT");}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw error(503,"AI_INTERRUPTED");}
        catch(ExecutionException failed){
            if(failed.getCause() instanceof HttpTimeoutException)throw error(504,"AI_TIMEOUT");
            if(failed.getCause() instanceof BodyLimitException)throw error(502,"AI_INVALID_RESPONSE");
            throw error(502,"AI_CONNECTION_FAILED");
        }catch(ResumeException known){throw known;}
        catch(RuntimeException invalid){throw error(502,"AI_INVALID_RESPONSE");}
        finally{if(pending!=null && !pending.isDone())pending.cancel(true);}
    }
    private static ResumeException error(int status,String code){return new ResumeException(status,code,"生成服务暂时无法完成请求，未覆盖已有内容，请稍后重试");}
    private static final class BodyLimitException extends RuntimeException { }
    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result=new CompletableFuture<>();private Flow.Subscription subscription;
        BoundedBody(int limit){this.limit=limit;}
        public CompletionStage<byte[]> getBody(){return result;}
        public void onSubscribe(Flow.Subscription value){if(subscription!=null){value.cancel();return;}subscription=value;value.request(1);}
        public void onNext(List<ByteBuffer> buffers){
            for(var buffer:buffers){
                if(buffer.remaining()>limit-bytes.size()){subscription.cancel();result.completeExceptionally(new BodyLimitException());return;}
                byte[] chunk=new byte[buffer.remaining()];buffer.get(chunk);bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        public void onError(Throwable failure){result.completeExceptionally(failure);}
        public void onComplete(){result.complete(bytes.toByteArray());}
    }
}
