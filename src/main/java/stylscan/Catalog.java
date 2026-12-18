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
    record Store(String name,String domain,String currency) {}
    record Product(Map<String,Object> display,String keywords,double[] fallback) {}
    record Result(List<Object> items,List<String> stores) {}
    record Batch(List<Product> products,List<String> stores) {}
    static final List<Store> STORES=List.of(
        new Store("tentree","www.tentree.com","USD"),
        new Store("Allbirds","www.allbirds.com","USD"),
        new Store("Colorful Standard","colorfulstandard.com","EUR"),
        new Store("Kith","kith.com","USD"));
    static volatile Batch snapshot=new Batch(List.of(),List.of());
    static final Map<String,double[]> signatures=new ConcurrentHashMap<>();
    static CompletableFuture<Batch> pending;
    static volatile long expires;

    static byte[] get(String url, int seconds) throws Exception {
        HttpRequest req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(seconds))
            .header("User-Agent","StylScan/1.0").GET().build();
        HttpResponse<byte[]> r=Main.HTTP.send(req,HttpResponse.BodyHandlers.ofByteArray());
        if(r.statusCode()!=200) throw new IOException("Catalog unavailable");
        return r.body();
    }
    static boolean imageHost(String url,Store store) {
        try {
            URI u=URI.create(url);
            return "https".equals(u.getScheme()) && (store.domain.equals(u.getHost())
                || "cdn.shopify.com".equals(u.getHost()) || store.domain.equals("www."+u.getHost()));
        } catch(Exception e) {return false;}
    }
    static List<Product> fetch(Store store) throws Exception {
        String base="https://"+store.domain;
        Map<String,Object> data=object(parse(new String(get(base+"/products.json?limit=30",9),
            java.nio.charset.StandardCharsets.UTF_8)));
        List<Product> result=new ArrayList<>();
        for(Object raw:array(data.get("products"))) {
            Map<String,Object> p=object(raw);
            String handle=str(p.get("handle")), title=str(p.get("title"));
            if(!handle.matches("[a-zA-Z0-9_-]+") || title.isEmpty()) continue;
            Map<String,Object> available=null;
            for(Object v:array(p.get("variants"))) {
                Map<String,Object> variant=object(v);
                if(Boolean.TRUE.equals(variant.get("available"))) {available=variant;break;}
            }
            List<Object> images=array(p.get("images"));
            if(available==null || images.isEmpty()) continue;
            String image=str(object(images.get(0)).get("src"));
            if(!imageHost(image,store)) continue;
            String keywords=(title+" "+handle+" "+str(p.get("product_type"))+" "+str(p.get("tags"))).toLowerCase(Locale.ROOT);
            Map<String,Object> display=Map.of("title",title,"url",base+"/products/"+handle,
                "image",image,"price",str(available.get("price")),"currency",store.currency,"seller",store.name);
            result.add(new Product(display,keywords,estimated(keywords)));
        }
        return result;
    }
    static synchronized CompletableFuture<Batch> start() {
        if(pending!=null && !pending.isDone()) return pending;
        if(!snapshot.products.isEmpty() && System.currentTimeMillis()<expires)
            return CompletableFuture.completedFuture(snapshot);
        pending=CompletableFuture.supplyAsync(()->{
            List<Product> products=new ArrayList<>();
            List<String> stores=new ArrayList<>();
            try(ExecutorService pool=Executors.newVirtualThreadPerTaskExecutor()) {
                List<Callable<List<Product>>> tasks=STORES.stream()
                    .<Callable<List<Product>>>map(s->()->fetch(s)).toList();
                List<Future<List<Product>>> futures=pool.invokeAll(tasks,12,TimeUnit.SECONDS);
                for(int i=0;i<futures.size();i++) {
                    try {
                        List<Product> found=futures.get(i).get();
                        if(!found.isEmpty()) {products.addAll(found);stores.add(STORES.get(i).name);}
                    } catch(Exception ignored) {}
                }
            } catch(InterruptedException ex) {Thread.currentThread().interrupt();}
            if(products.isEmpty()) return snapshot;
            Batch batch=new Batch(List.copyOf(products),List.copyOf(stores));
            expires=System.currentTimeMillis()+(stores.size()==STORES.size()
                ?Duration.ofMinutes(30).toMillis():Duration.ofMinutes(1).toMillis());
            snapshot=batch;
            Thread.startVirtualThread(()->prepareImages(batch));
            return batch;
        },command->Thread.startVirtualThread(command));
        return pending;
    }
    static void warm() {start();}
    static Batch load() {
        if(!snapshot.products.isEmpty()) {start(); return snapshot;}
        try {
            Batch b=start().get(15,TimeUnit.SECONDS);
            if(!b.products.isEmpty()) return b;
        } catch(Exception ignored) {}
        throw new Main.Problem(503,"Mağaza kataloqları hazırda əlçatan deyil. Sonra yenidən cəhd edin.");
    }
    static void prepareImages(Batch batch) {
        Semaphore slots=new Semaphore(8);
        try(ExecutorService pool=Executors.newVirtualThreadPerTaskExecutor()) {
            for(Product p:batch.products) pool.submit(()->{
                String image=str(p.display.get("image"));
                if(signatures.containsKey(image)) return;
                try {
                    slots.acquire();
                    try {
                        String thumb=image+(image.contains("?")?"&":"?")+"width=160";
                        BufferedImage img=ImageIO.read(new ByteArrayInputStream(get(thumb,7)));
                        if(img!=null) signatures.put(image,features(img));
                    } finally {slots.release();}
                } catch(Exception ignored) {}
            });
        }
    }
    static Result search(BufferedImage image) {
        Batch b=load();
        double[] f=features(image);
        Map<String,double[]> ready=Map.copyOf(signatures);
        List<Product> ranked=new ArrayList<>(b.products);
        ranked.sort(Comparator.comparingDouble(p->distance(f,
            ready.getOrDefault(str(p.display.get("image")),p.fallback))));
        return new Result(ranked.stream().limit(12).map(p->(Object)p.display).toList(),b.stores);
    }
    static Result category(String q) {
        Batch b=load();
        List<Object> items=b.products.stream().filter(p->p.keywords.contains(q)).limit(12)
            .map(p->(Object)p.display).toList();
        return new Result(items,b.stores);
    }
    static double[] estimated(String words) {
        String[] names={"black","white","gray","grey","beige","brown","red","orange","yellow","green","blue","purple","pink","navy","olive"};
        int[] colors={0x252525,0xeaeaea,0x888888,0x888888,0xbeaa87,0x704628,0xbe2d2d,0xdc7828,0xdcc332,0x417341,0x375aaa,0x824696,0xdc87a5,0x293854,0x687345};
        int color=0x999999;
        for(int i=0;i<names.length;i++) if(words.contains(names[i])) {color=colors[i];break;}
        BufferedImage img=new BufferedImage(32,32,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();g.setColor(new Color(color));g.fillRect(0,0,32,32);g.dispose();
        return features(img);
    }
    static double[] features(BufferedImage src) {
        BufferedImage small=new BufferedImage(32,32,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=small.createGraphics();
        g.setColor(Color.WHITE);g.fillRect(0,0,32,32);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src,0,0,32,32,null);g.dispose();
        double[] f=new double[72];
        double[][] lum=new double[32][32];
        for(int y=0;y<32;y++) for(int x=0;x<32;x++) {
            int rgb=small.getRGB(x,y), r=(rgb>>16)&255, b=rgb&255, gr=(rgb>>8)&255;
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
