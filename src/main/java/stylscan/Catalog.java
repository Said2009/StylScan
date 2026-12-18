package stylscan;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import static stylscan.Json.*;

final class Catalog {
    record Store(String name,String domain) {}
    record Product(Map<String,Object> display,String keywords,double[] features) {}
    record Result(List<Object> items,List<String> stores) {}
    static final List<Store> STORES=List.of(
        new Store("tentree","www.tentree.com"),
        new Store("Allbirds","www.allbirds.com"));
    static List<Product> cached=List.of();
    static List<String> active=List.of();
    static long expires=0;
    static final Semaphore SLOTS=new Semaphore(8);

    static byte[] get(String url) throws Exception {
        HttpRequest req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
            .header("User-Agent","StylScan/1.0").GET().build();
        HttpResponse<byte[]> r=Main.HTTP.send(req,HttpResponse.BodyHandlers.ofByteArray());
        if(r.statusCode()!=200) throw new IOException("Catalog unavailable");
        return r.body();
    }
    static Map<String,Object> getJson(String url) throws Exception {
        return object(parse(new String(get(url),java.nio.charset.StandardCharsets.UTF_8)));
    }
    static boolean imageHost(String url,Store store) {
        try {
            URI u=URI.create(url);
            return "https".equals(u.getScheme()) && (store.domain.equals(u.getHost())
                || "cdn.shopify.com".equals(u.getHost()) || store.domain.substring(4).equals(u.getHost()));
        } catch(Exception e) {return false;}
    }
    static synchronized void load() {
        if(System.currentTimeMillis()<expires && !cached.isEmpty()) return;
        List<Callable<Product>> tasks=new ArrayList<>();
        List<String> stores=new ArrayList<>();
        for(Store store:STORES) {
            try {
                String base="https://"+store.domain;
                String currency="";
                try {currency=str(getJson(base+"/meta.json").get("currency"));} catch(Exception ignored) {}
                List<Object> products=array(getJson(base+"/products.json?limit=50").get("products"));
                if(products.isEmpty()) continue;
                stores.add(store.name);
                final String cur=currency;
                for(Object raw:products) {
                    Map<String,Object> p=object(raw);
                    String handle=str(p.get("handle")), title=str(p.get("title"));
                    if(!handle.matches("[a-zA-Z0-9_-]+") || title.isEmpty()) continue;
                    Map<String,Object> available=null;
                    for(Object v:array(p.get("variants"))) {
                        Map<String,Object> variant=object(v);
                        if(Boolean.TRUE.equals(variant.get("available"))) {available=variant;break;}
                    }
                    if(available==null) continue;
                    List<Object> images=array(p.get("images"));
                    if(images.isEmpty()) continue;
                    String image=str(object(images.get(0)).get("src"));
                    if(!imageHost(image,store)) continue;
                    String price=str(available.get("price"));
                    String keywords=(title+" "+str(p.get("product_type"))+" "+str(p.get("tags"))).toLowerCase(Locale.ROOT);
                    Map<String,Object> display=Map.of("title",title,"url",base+"/products/"+handle,
                        "image",image,"price",price,"currency",cur,"seller",store.name);
                    tasks.add(()->{
                        SLOTS.acquire();
                        try {
                            String thumb=image+(image.contains("?")?"&":"?")+"width=160";
                            BufferedImage img=ImageIO.read(new ByteArrayInputStream(get(thumb)));
                            if(img==null) return null;
                            return new Product(display,keywords,features(img));
                        } catch(Exception ex) {return null;}
                        finally {SLOTS.release();}
                    });
                }
            } catch(Exception ignored) {}
        }
        List<Product> products=new ArrayList<>();
        try(ExecutorService pool=Executors.newVirtualThreadPerTaskExecutor()) {
            for(Future<Product> f:pool.invokeAll(tasks)) {
                try {Product p=f.get();if(p!=null) products.add(p);} catch(Exception ignored) {}
            }
        } catch(InterruptedException ex) {Thread.currentThread().interrupt();}
        if(!products.isEmpty()) {
            cached=List.copyOf(products);active=List.copyOf(stores);
            expires=System.currentTimeMillis()+Duration.ofMinutes(30).toMillis();
        } else if(cached.isEmpty()) throw new Main.Problem(503,"Mağaza kataloqları hazırda əlçatan deyil. Sonra yenidən cəhd edin.");
    }
    static Result search(BufferedImage image) {
        load();
        double[] f=features(image);
        List<Product> ranked=new ArrayList<>(cached);
        ranked.sort(Comparator.comparingDouble(p->distance(f,p.features)));
        return new Result(ranked.stream().limit(12).map(p->(Object)p.display).toList(),active);
    }
    static Result category(String q) {
        load();
        List<Object> items=cached.stream().filter(p->p.keywords.contains(q)).limit(12)
            .map(p->(Object)p.display).toList();
        return new Result(items,active);
    }
    static double[] features(BufferedImage src) {
        BufferedImage small=new BufferedImage(32,32,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=small.createGraphics();
        g.setColor(Color.WHITE);g.fillRect(0,0,32,32);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src,0,0,32,32,null);g.dispose();
        double[] f=new double[16+48+8];
        double[][] lum=new double[32][32];
        for(int y=0;y<32;y++) for(int x=0;x<32;x++) {
            int rgb=small.getRGB(x,y), r=(rgb>>16)&255, b=(rgb)&255, gr=(rgb>>8)&255;
            float[] hsv=Color.RGBtoHSB(r,gr,b,null);
            int bin=hsv[1]<.16 ? 12+Math.min(3,(int)(hsv[2]*4)) : Math.min(11,(int)(hsv[0]*12));
            f[bin]+=1.0/1024;
            int cell=(y/8*4+x/8)*3+16;
            f[cell]+=r/(255.0*64);f[cell+1]+=gr/(255.0*64);f[cell+2]+=b/(255.0*64);
            lum[y][x]=(.2126*r+.7152*gr+.0722*b)/255;
        }
        double sum=0;
        for(int y=1;y<31;y++) for(int x=1;x<31;x++) {
            double dx=lum[y][x+1]-lum[y][x-1],dy=lum[y+1][x]-lum[y-1][x];
            double mag=Math.hypot(dx,dy);
            int bin=(int)((((Math.atan2(dy,dx)+Math.PI)%Math.PI)/Math.PI)*8);
            f[64+Math.min(7,bin)]+=mag;sum+=mag;
        }
        if(sum>0) for(int i=64;i<72;i++) f[i]/=sum;
        return f;
    }
    static double distance(double[] a,double[] b) {
        double color=0,layout=0,edge=0;
        for(int i=0;i<16;i++) color+=Math.abs(a[i]-b[i])/2;
        for(int i=16;i<64;i++) layout+=Math.abs(a[i]-b[i])/48;
        for(int i=64;i<72;i++) edge+=Math.abs(a[i]-b[i])/2;
        return .50*color+.30*layout+.20*edge;
    }
}
