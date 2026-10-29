package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.v1.ContractJson;
import com.jobassistant.modules.resume.service.ResumeException;
import com.jobassistant.modules.resume.service.generation.DeepSeekGenerationModel;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;

/** Local fictional HTTP provider: tests transport limits, not live model quality or fact validation. */
class DeepSeekGenerationModelTest {
    HttpServer server;ExecutorService serverWorkers;String base;
    AtomicInteger status=new AtomicInteger(200), calls=new AtomicInteger();
    AtomicReference<String> response=new AtomicReference<>(),request=new AtomicReference<>(),auth=new AtomicReference<>();
    CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);volatile boolean hold;
    @BeforeEach void setup() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);base="http://127.0.0.1:"+server.getAddress().getPort();
        serverWorkers=Executors.newCachedThreadPool();server.setExecutor(serverWorkers);
        server.createContext("/chat/completions",exchange->{
            try {
                calls.incrementAndGet();auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                request.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));entered.countDown();
                if(hold)release.await(5,TimeUnit.SECONDS);
                byte[] bytes=response.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status.get(),bytes.length);exchange.getResponseBody().write(bytes);
            }catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            catch(java.io.IOException disconnected){/* Cancellation/size-limit intentionally closes the connection. */}
            finally{exchange.close();}
        });
        response.set(envelope("{\"fictional\":true}","stop"));server.start();
    }
    @AfterEach void cleanup(){release.countDown();server.stop(0);serverWorkers.shutdownNow();Thread.interrupted();}
    DeepSeekGenerationModel client(int seconds){return new DeepSeekGenerationModel("resume-test-key","fictional-model",base,seconds);}
    static String envelope(String content,String finish){return ContractJson.write(Map.of("choices",List.of(Map.of("finish_reason",finish,"message",Map.of("content",content)))));}
    void expect(String code,Runnable action){assertThatThrownBy(action::run).isInstanceOfSatisfying(ResumeException.class,e->assertThat(e.code()).isEqualTo(code));}
    @Test void sendsStructuredJsonRequestWithoutAutomaticRetry(){
        assertThat(client(2).generate("only JSON","{\"confirmedBasis\":{}}" )).isEqualTo("{\"fictional\":true}");
        assertThat(auth.get()).isEqualTo("Bearer resume-test-key");
        var body=ContractJson.read(request.get(),Map.class);
        assertThat(body.get("model")).isEqualTo("fictional-model");assertThat(body.get("stream")).isEqualTo(false);
        assertThat(body.get("response_format")).isEqualTo(Map.of("type","json_object"));assertThat(calls.get()).isEqualTo(1);
    }
    @Test void rejectsUnconfiguredWithoutCallingNetwork(){
        var missing=new DeepSeekGenerationModel("","deepseek-flash","https://api.deepseek.com",1);
        assertThat(missing.configured()).isFalse();expect("AI_NOT_CONFIGURED",()->missing.generate("json","{}"));assertThat(calls.get()).isZero();
    }
    @Test void rejectsCredentialForwardingToArbitraryEndpoint(){
        for(var endpoint:List.of(base,"http://api.deepseek.com","https://example.org","https://api.deepseek.com/evil","https://user@api.deepseek.com","https://api.deepseek.com#fragment"))
            assertThatThrownBy(()->new DeepSeekGenerationModel("private-real-key","model",endpoint,5)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void checksStatusesAndDoesNotEchoProviderBodies(){
        for(var item:Map.of(401,"AI_AUTH_FAILED",403,"AI_AUTH_FAILED",429,"AI_RATE_LIMITED",500,"AI_UPSTREAM_FAILED",302,"AI_UPSTREAM_FAILED").entrySet()){
            status.set(item.getKey());response.set("private-provider-body");
            assertThatThrownBy(()->client(2).generate("json","{}")).isInstanceOfSatisfying(ResumeException.class,e->{
                assertThat(e.code()).isEqualTo(item.getValue());assertThat(e.getMessage()).doesNotContain("private-provider-body","resume-test-key");});
        }
        assertThat(calls.get()).isEqualTo(5);
    }
    @Test void rejectsTruncationDuplicateFieldsAndMalformedEnvelope(){
        for(var body:List.of(envelope("{}","length"),"{\"choices\":[],\"choices\":[]}","{\"choices\":[]} trailing","{}",envelope(" ","stop"),"not json")){
            response.set(body);expect("AI_INVALID_RESPONSE",()->client(2).generate("json","{}"));
        }
    }
    @Test void boundsProviderBodyAndModelContent(){
        response.set("x".repeat(600*1024));expect("AI_INVALID_RESPONSE",()->client(2).generate("json","{}"));
        response.set(envelope("x".repeat(129*1024),"stop"));expect("AI_INVALID_RESPONSE",()->client(2).generate("json","{}"));
    }
    @Test void boundsInputBeforeNetwork(){expect("INVALID_GENERATION_INPUT",()->client(2).generate("json","中".repeat(33*1024)));assertThat(calls.get()).isZero();}
    @Test void entireCallHasDeadline(){hold=true;expect("AI_TIMEOUT",()->client(1).generate("json","{}"));assertThat(calls.get()).isEqualTo(1);}
    @Test void interruptionCancelsRequestAndPreservesInterruptFlag() throws Exception {
        hold=true;var failure=new AtomicReference<Throwable>();var interrupted=new AtomicBoolean();
        var thread=new Thread(()->{try{client(5).generate("json","{}");}catch(Throwable e){failure.set(e);interrupted.set(Thread.currentThread().isInterrupted());}});
        thread.start();assertThat(entered.await(2,TimeUnit.SECONDS)).isTrue();thread.interrupt();thread.join(2000);
        assertThat(thread.isAlive()).isFalse();assertThat(failure.get()).isInstanceOfSatisfying(ResumeException.class,e->assertThat(e.code()).isEqualTo("AI_INTERRUPTED"));
        assertThat(interrupted.get()).isTrue();assertThat(calls.get()).isEqualTo(1);
    }
}
