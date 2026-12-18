package stylscan;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import static stylscan.Json.*;

public class Main {
    static final String SUPA=env("SUPABASE_URL").replaceAll("/+$","");
    static final String KEY=env("SUPABASE_ANON_KEY");
    static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL).build();
    static String env(String k) { return System.getenv().getOrDefault(k,"").trim(); }
    static boolean authReady() { return !SUPA.isEmpty() && !KEY.isEmpty(); }
    public static void main(String[] args) throws Exception {
        int port=Integer.parseInt(System.getenv().getOrDefault("PORT","8080"));
        HttpServer s=HttpServer.create(new InetSocketAddress("0.0.0.0",port),0);
        s.createContext("/", Main::handle);
        s.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        s.start();
        Catalog.warm();
        System.out.println("StylScan listening on port "+port);
    }
    static void handle(HttpExchange e) throws IOException {
        try {
            String path=e.getRequestURI().getPath(), method=e.getRequestMethod();
            if(path.equals("/health") && method.equals("GET")) { send(e,200,Map.of("status","ok")); return; }
            if(path.equals("/api/config") && method.equals("GET")) {
                send(e,200,Map.of("auth",authReady(),"search",true)); return;
            }
            if(path.equals("/api/catalog") && method.equals("GET")) {
                String query=e.getRequestURI().getRawQuery();
                String q=query!=null && query.startsWith("q=")?URLDecoder.decode(query.substring(2),StandardCharsets.UTF_8):"";
                if(!Set.of("jacket","shirt","trousers","shoes").contains(q)) throw new Problem(400,"Kateqoriya uyğun deyil.");
                Catalog.Result result=Catalog.category(q);
                send(e,200,Map.of("items",result.items(),"stores",result.stores())); return;
            }
            if(path.startsWith("/api/")) {
                if(path.equals("/api/history") && method.equals("GET")) {
                    Map<String,Object> user=user(e);
                    send(e,200,Map.of("history",array(object(user.get("user_metadata")).get("stylscan_history")))); return;
                }
                if(!method.equals("POST")) { send(e,405,Map.of("error","Metod dəstəklənmir.")); return; }
                Map<String,Object> body=body(e);
                if(path.startsWith("/api/auth/")) {
                    if(!authReady()) throw new Problem(503,"Supabase hələ sazlanmayıb.");
                    String action=path.substring("/api/auth/".length());
                    String endpoint=switch(action) {
                        case "signup" -> "/auth/v1/signup";
                        case "login" -> "/auth/v1/token?grant_type=password";
                        case "refresh" -> "/auth/v1/token?grant_type=refresh_token";
                        default -> throw new Problem(404,"Səhifə tapılmadı.");
                    };
                    Map<String,Object> data;
                    if(action.equals("refresh")) data=Map.of("refresh_token",str(body.get("refresh_token")));
                    else data=Map.of("email",str(body.get("email")),"password",str(body.get("password")));
                    Map<String,Object> result=supa("POST",endpoint,data,KEY);
                    Map<String,Object> out=new LinkedHashMap<>();
                    out.put("access_token",result.get("access_token"));
                    out.put("refresh_token",result.get("refresh_token"));
                    out.put("email",object(result.get("user")).getOrDefault("email",str(body.get("email"))));
                    send(e,200,out); return;
                }
                if(path.equals("/api/scan")) {
                    Map<String,Object> user=e.getRequestHeaders().getFirst("Authorization")==null
                        ? Collections.emptyMap() : user(e);
                    String image=str(body.get("image"));
                    if(image.length()>7_000_000 || image.isEmpty()) throw new Problem(400,"Şəkil ölçüsü uyğun deyil.");
                    byte[] bytes;
                    try { bytes=Base64.getDecoder().decode(image); }
                    catch(IllegalArgumentException ex) { throw new Problem(400,"Şəkil formatı uyğun deyil."); }
                    BufferedImage picture=ImageIO.read(new ByteArrayInputStream(bytes));
                    if(picture==null) throw new Problem(400,"JPG və ya PNG şəkli seçin.");
                    Catalog.Result matches=Catalog.search(picture);
                    List<Object> items=matches.items();
                    if(user.isEmpty()) {
                        send(e,200,Map.of("items",items,"saved",false,"stores",matches.stores())); return;
                    }
                    List<Object> history=new ArrayList<>();
                    history.add(Map.of("date",Instant.now().toString(),"items",items));
                    history.addAll(array(object(user.get("user_metadata")).get("stylscan_history")));
                    if(history.size()>8) history=new ArrayList<>(history.subList(0,8));
                    boolean saved=true;
                    try { supa("PUT","/auth/v1/user",Map.of("data",Map.of("stylscan_history",history)),bearer(e)); }
                    catch(Problem ex) { saved=false; }
                    send(e,200,Map.of("items",items,"saved",saved,"stores",matches.stores())); return;
                }
                throw new Problem(404,"Səhifə tapılmadı.");
            }
            if(!method.equals("GET")) { send(e,405,Map.of("error","Metod dəstəklənmir.")); return; }
            String file=switch(path) {
                case "/" -> "index.html";
                case "/style.css" -> "style.css";
                case "/app.js" -> "app.js";
                case "/hero.svg" -> "hero.svg";
                default -> "";
            };
            if(file.isEmpty()) { send(e,404,Map.of("error","Səhifə tapılmadı.")); return; }
            try(InputStream in=Main.class.getResourceAsStream("/web/"+file)) {
                if(in==null) throw new IOException("Resource missing");
                byte[] data=in.readAllBytes();
                String type=file.endsWith(".html")?"text/html; charset=utf-8":file.endsWith(".css")?"text/css; charset=utf-8":file.endsWith(".js")?"text/javascript; charset=utf-8":"image/svg+xml";
                e.getResponseHeaders().set("Content-Type",type);
                e.sendResponseHeaders(200,data.length); e.getResponseBody().write(data);
            }
        } catch(Problem p) { send(e,p.status,Map.of("error",p.getMessage())); }
        catch(Exception ex) { send(e,502,Map.of("error","Sorğunu tamamlamaq olmadı. Bir az sonra yenidən cəhd edin.")); }
        finally { e.close(); }
    }
    static class Problem extends RuntimeException {
        final int status;
        Problem(int status,String message) { super(message); this.status=status; }
    }
    static Map<String,Object> body(HttpExchange e) throws IOException {
        byte[] b=e.getRequestBody().readNBytes(7_100_001);
        if(b.length>7_100_000) throw new Problem(413,"Şəkil çox böyükdür.");
        try { return object(parse(new String(b,StandardCharsets.UTF_8))); }
        catch(RuntimeException ex) { throw new Problem(400,"Sorğu formatı uyğun deyil."); }
    }
    static String bearer(HttpExchange e) {
        String h=e.getRequestHeaders().getFirst("Authorization");
        if(h==null || !h.startsWith("Bearer ") || h.length()<9) throw new Problem(401,"Əvvəlcə hesabınıza daxil olun.");
        return h.substring(7);
    }
    static Map<String,Object> user(HttpExchange e) throws Exception {
        if(!authReady()) throw new Problem(503,"Supabase hələ sazlanmayıb.");
        return supa("GET","/auth/v1/user",null,bearer(e));
    }
    static Map<String,Object> supa(String method,String path,Object data,String token) throws Exception {
        HttpRequest.Builder b=HttpRequest.newBuilder(URI.create(SUPA+path)).timeout(Duration.ofSeconds(25))
            .header("apikey",KEY).header("Content-Type","application/json");
        if(!token.equals(KEY)) b.header("Authorization","Bearer "+token);
        b.method(method,data==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(write(data)));
        HttpResponse<String> r=HTTP.send(b.build(),HttpResponse.BodyHandlers.ofString());
        if(r.statusCode()>=400) {
            if(path.startsWith("/auth/v1/user")) throw new Problem(401,"Sessiya bitib. Yenidən daxil olun.");
            throw new Problem(r.statusCode()==429?429:400,"Giriş mümkün olmadı. Məlumatları və e-poçt təsdiqini yoxlayın.");
        }
        return object(parse(r.body()));
    }
    static void send(HttpExchange e,int code,Object data) throws IOException {
        byte[] bytes=write(data).getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
        e.getResponseHeaders().set("Cache-Control","no-store");
        e.sendResponseHeaders(code,bytes.length); e.getResponseBody().write(bytes);
    }
}
