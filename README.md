# StylScan

Şəkil əsasında geyim axtarışı. Frontend HTML, CSS və JavaScript ilə, backend Java 21 ilə hazırlanıb.

## Yerli işə salma

Java 21 JDK quraşdırıldıqdan sonra Windows-da `run.cmd` faylını işə salın. Brauzerdə http://localhost:8080 ünvanını açın.

Yalnız yığmaq üçün `build.cmd` istifadə edin. Nəticə `build/stylscan.jar` faylıdır.

## Mağaza axtarışı

Tətbiq tentree, Allbirds, Colorful Standard və Kith mağazalarının açıq kataloqlarından məhsulları oxuyur. Hər mağazada ilk 30 məhsul üzrə mövcud variantlar seçilir. Şəkil yükləndikdə rəng, yerləşmə və kənar xüsusiyyətləri müqayisə olunur. Kataloq şəkilləri arxa planda hazırlanır. Hazır olmayan şəkillər üçün məhsul adındakı rəng məlumatı istifadə edilir. Məlumatlar 30 dəqiqə yadda saxlanılır. Əlçatan olmayan mağazalar üçün daha tez təkrar cəhd edilir.

Nəticələr təxmini oxşarlıq göstərir. Tam eyni məhsulu, ölçünü və ya ölkənizə çatdırılmanı təsdiqləmir. Qiymət və mövcudluğu mağazanın səhifəsində yoxlayın. Şəkil StylScan serverində işlənir. Kataloq əlçatanlığı mağazaların qaydalarından asılıdır.

## Supabase

Supabase layihəsində Project Settings → API bölməsindən Project URL və publishable/anon key götürün. Render xidmətinin Environment bölməsinə aşağıdakı dəyişənləri əlavə edin.

- `SUPABASE_URL`
- `SUPABASE_ANON_KEY`

Supabase Auth → URL Configuration bölməsində Site URL olaraq Render saytının tam ünvanını yazın. E-poçtla qeydiyyat və giriş Supabase Auth üzərindən işləyir. Son səkkiz axtarış istifadəçinin Supabase Auth metadata sahəsində saxlanılır. Hesabsız axtarış tarixçəsi yalnız cari brauzer sessiyasında qalır. Açarları repoya əlavə etməyin.

## Render

1. Layihəni Git repozitoriyasına göndərin.
2. Render-də New Web Service seçin və repozitoriyanı göstərin.
3. Runtime olaraq Docker, plan olaraq uyğun planı seçin. Dockerfile layihəni yığır.
4. Supabase dəyişənlərini Environment bölməsinə əlavə edin. Onlar olmadan qonaq axtarışı işləyir, hesab funksiyaları açılmır.
5. Deploy tamamlandıqda Render-in verdiyi URL-ni açın. `/health` ünvanı xidmətin vəziyyətini göstərir.

`render.yaml` Blueprint ilə yerləşdirmə üçün də mövcuddur. Pulsuz Render xidməti fəaliyyətsizlik zamanı dayana bilər. Plan limitlərini Render panelində yoxlayın.

## UptimeRobot

New Monitor → HTTP(s) seçin. URL sahəsinə Render saytının tam ünvanını və `/health` yolunu yazın. Məsələn, `https://SIZIN-SAYTIN.onrender.com/health`. Mövcud plan imkan verirsə 5 dəqiqə interval seçin. Monitor xidmətin fasiləsiz işləyəcəyinə zəmanət vermir.

## Fayllar

- `src/main/java/stylscan/` — Java serveri və kataloq müqayisəsi
- `src/main/resources/web/` — veb interfeys
- `Dockerfile` və `render.yaml` — yerləşdirmə
