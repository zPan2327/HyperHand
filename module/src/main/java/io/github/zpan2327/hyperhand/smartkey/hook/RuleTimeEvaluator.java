package io.github.zpan2327.hyperhand.smartkey.hook;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.util.Log;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * 规则级「生效时间段」判定（运行在 system_server 按键热路径，纯本地计算、无网络）。
 *
 * <ul>
 *   <li>{@code all}：全天；</li>
 *   <li>{@code day} / {@code night}：按**当地时区**与当天**日出 / 日落**时刻判定，
 *       日出日落由 NOAA 太阳位置公式按日期 + 纬度 + 经度计算；</li>
 *   <li>{@code custom}：本地时间的 {@code [start, end)} 区间，跨零点（start &gt; end）按夜间跨日处理。</li>
 * </ul>
 *
 * <p>位置来源：优先系统 {@link LocationManager} 的最近一次定位（system_server 通常持有位置权限）；
 * 拿不到时退回「时区 → 代表城市经纬度」表（覆盖全球主要时区），仍未知时用 UTC 偏移推算经度。
 * 结果按「日期 + 位置 + 时区偏移」缓存，热路径只做一次查表比较。
 */
final class RuleTimeEvaluator {

    static final String MODE_ALL = "all";
    static final String MODE_DAY = "day";
    static final String MODE_NIGHT = "night";
    static final String MODE_CUSTOM = "custom";

    private static final long LOCATION_TTL_MS = 30L * 60L * 1000L;

    private static volatile double sLat = Double.NaN;
    private static volatile double sLon = Double.NaN;
    private static volatile long sLocAt = 0L;

    // 缓存当天日出日落（本地分钟）
    private static volatile int sCacheKey = 0;
    private static volatile int sSunriseMin = -1;
    private static volatile int sSunsetMin = -1;
    private static volatile boolean sPolarDay = false;
    private static volatile boolean sPolarNight = false;

    private RuleTimeEvaluator() {}

    /** 规则在当前时刻是否处于生效时间段内。任何异常都按「生效」处理，避免配置问题导致按键失灵。 */
    static boolean matches(String mode, int startMin, int endMin, long nowMs, Context ctx) {
        try {
            if (mode == null || mode.length() == 0 || MODE_ALL.equals(mode)) return true;
            TimeZone tz = TimeZone.getDefault();
            int offsetMin = tz.getOffset(nowMs) / 60000;
            int minute = (int) (((nowMs / 60000L) + offsetMin) % 1440L);
            if (minute < 0) minute += 1440;

            if (MODE_CUSTOM.equals(mode)) {
                return inRange(minute, clampMinute(startMin), clampMinute(endMin));
            }
            if (MODE_DAY.equals(mode) || MODE_NIGHT.equals(mode)) {
                Sun sun = sunFor(nowMs, tz, ctx);
                boolean day;
                if (sun.polarNight) day = false;
                else if (sun.polarDay) day = true;
                else day = inRange(minute, sun.riseMin, sun.setMin);
                return MODE_DAY.equals(mode) ? day : !day;
            }
            return true;
        } catch (Throwable t) {
            Log.w(PoCConfig.TAG, "RuleTimeEvaluator error, treat as in-window: " + t);
            return true;
        }
    }

    private static int clampMinute(int v) {
        if (v < 0) return 0;
        if (v >= 1440) return 1439;
        return v;
    }

    /** 判断本地分钟 minute 是否落在 [start, end) 内；start == end 视为全天；start > end 表示跨零点。 */
    static boolean inRange(int minute, int start, int end) {
        if (start == end) return true;
        if (start < end) return minute >= start && minute < end;
        return minute >= start || minute < end;
    }

    // ---------------------------------------------------------------- 日出 / 日落

    private static final class Sun {
        int riseMin;
        int setMin;
        boolean polarDay;
        boolean polarNight;
    }

    private static Sun sunFor(long nowMs, TimeZone tz, Context ctx) {
        ensureLocation(ctx);
        double lat = sLat;
        double lon = sLon;
        if (Double.isNaN(lat) || Double.isNaN(lon)) {
            double[] fallback = zoneCoords(tz);
            lat = fallback[0];
            lon = fallback[1];
        }
        Calendar cal = Calendar.getInstance(tz);
        cal.setTimeInMillis(nowMs);
        int doy = cal.get(Calendar.DAY_OF_YEAR);
        int offsetMin = tz.getOffset(nowMs) / 60000;
        int key = (doy * 31 + offsetMin) * 31 + (int) Math.round(lat * 2) * 31 + (int) Math.round(lon * 2);
        if (key == sCacheKey && sSunriseMin >= 0) {
            Sun cached = new Sun();
            cached.riseMin = sSunriseMin;
            cached.setMin = sSunsetMin;
            cached.polarDay = sPolarDay;
            cached.polarNight = sPolarNight;
            return cached;
        }
        Sun sun = computeSun(doy, lat, lon, offsetMin);
        sSunriseMin = sun.riseMin;
        sSunsetMin = sun.setMin;
        sPolarDay = sun.polarDay;
        sPolarNight = sun.polarNight;
        sCacheKey = key;
        return sun;
    }

    /**
     * NOAA 简化太阳位置公式。返回本地分钟（0..1439）。
     * 极昼/极夜时 riseMin/setMin 无意义，由 polarDay / polarNight 标记。
     */
    static Sun computeSun(int doy, double latDeg, double lonDeg, int offsetMin) {
        Sun out = new Sun();
        double gamma = 2.0 * Math.PI / 365.0 * (doy - 1);
        double eqTime = 229.18 * (0.000075
                + 0.001868 * Math.cos(gamma)
                - 0.032077 * Math.sin(gamma)
                - 0.014615 * Math.cos(2 * gamma)
                - 0.040849 * Math.sin(2 * gamma));
        double decl = 0.006918
                - 0.399912 * Math.cos(gamma)
                + 0.070257 * Math.sin(gamma)
                - 0.006758 * Math.cos(2 * gamma)
                + 0.000907 * Math.sin(2 * gamma)
                - 0.002697 * Math.cos(3 * gamma)
                + 0.00148 * Math.sin(3 * gamma);

        double latRad = Math.toRadians(latDeg);
        double zenith = Math.toRadians(90.833);
        double cosH = (Math.cos(zenith) / (Math.cos(latRad) * Math.cos(decl)))
                - Math.tan(latRad) * Math.tan(decl);
        if (cosH > 1.0) {
            out.polarNight = true;
            out.riseMin = 0;
            out.setMin = 0;
            return out;
        }
        if (cosH < -1.0) {
            out.polarDay = true;
            out.riseMin = 0;
            out.setMin = 1440;
            return out;
        }
        double ha = Math.toDegrees(Math.acos(cosH));
        double sunriseUtc = 720.0 - 4.0 * (lonDeg + ha) - eqTime;
        double sunsetUtc = 720.0 - 4.0 * (lonDeg - ha) - eqTime;
        out.riseMin = wrapMinute((int) Math.round(sunriseUtc + offsetMin));
        out.setMin = wrapMinute((int) Math.round(sunsetUtc + offsetMin));
        return out;
    }

    private static int wrapMinute(int m) {
        int v = m % 1440;
        return v < 0 ? v + 1440 : v;
    }

    // ---------------------------------------------------------------- 位置

    private static void ensureLocation(Context ctx) {
        if (ctx == null) return;
        if (!Double.isNaN(sLat) && System.currentTimeMillis() - sLocAt < LOCATION_TTL_MS) return;
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            Location best = null;
            String[] providers = new String[]{"gps", "network", "fused", "passive"};
            for (String p : providers) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l == null) continue;
                    if (best == null || l.getTime() > best.getTime()) best = l;
                } catch (Throwable ignored) { }
            }
            if (best != null) {
                sLat = best.getLatitude();
                sLon = best.getLongitude();
                sLocAt = System.currentTimeMillis();
            }
        } catch (Throwable t) {
            // 无位置权限 / 服务不可用：保持时区兜底
            sLocAt = System.currentTimeMillis();
        }
    }

    /** 时区兜底坐标：先查代表城市表，查不到按 UTC 偏移推经度（纬度取 35°N）。 */
    private static double[] zoneCoords(TimeZone tz) {
        double[] v = ZONE_COORDS.get(tz.getID());
        if (v != null) return v;
        double lon = (tz.getRawOffset() / 3600000.0) * 15.0;
        if (lon > 180) lon -= 360;
        if (lon < -180) lon += 360;
        return new double[]{35.0, lon};
    }

    private static final Map<String, double[]> ZONE_COORDS = new HashMap<String, double[]>();

    private static void put(String id, double lat, double lon) {
        ZONE_COORDS.put(id, new double[]{lat, lon});
    }

    static {
        // 中国 / 东亚
        put("Asia/Shanghai", 31.23, 121.47);
        put("Asia/Chongqing", 29.56, 106.55);
        put("Asia/Harbin", 45.80, 126.53);
        put("Asia/Urumqi", 43.83, 87.62);
        put("Asia/Kashgar", 39.47, 75.99);
        put("Asia/Hong_Kong", 22.32, 114.17);
        put("Asia/Macau", 22.20, 113.55);
        put("Asia/Taipei", 25.03, 121.57);
        put("Asia/Tokyo", 35.68, 139.69);
        put("Asia/Seoul", 37.57, 126.98);
        put("Asia/Pyongyang", 39.04, 125.76);
        put("Asia/Ulaanbaatar", 47.89, 106.91);
        // 东南亚 / 南亚
        put("Asia/Singapore", 1.35, 103.82);
        put("Asia/Kuala_Lumpur", 3.14, 101.69);
        put("Asia/Bangkok", 13.76, 100.50);
        put("Asia/Ho_Chi_Minh", 10.82, 106.63);
        put("Asia/Saigon", 10.82, 106.63);
        put("Asia/Manila", 14.60, 120.98);
        put("Asia/Jakarta", -6.21, 106.85);
        put("Asia/Makassar", -5.15, 119.43);
        put("Asia/Jayapura", -2.53, 140.72);
        put("Asia/Yangon", 16.87, 96.20);
        put("Asia/Dhaka", 23.81, 90.41);
        put("Asia/Kolkata", 22.57, 88.36);
        put("Asia/Calcutta", 22.57, 88.36);
        put("Asia/Kathmandu", 27.72, 85.32);
        put("Asia/Colombo", 6.93, 79.86);
        put("Asia/Karachi", 24.86, 67.01);
        put("Asia/Kabul", 34.53, 69.17);
        put("Asia/Tehran", 35.69, 51.39);
        // 中东 / 西亚
        put("Asia/Dubai", 25.20, 55.27);
        put("Asia/Muscat", 23.59, 58.41);
        put("Asia/Riyadh", 24.71, 46.68);
        put("Asia/Kuwait", 29.38, 47.98);
        put("Asia/Baghdad", 33.31, 44.36);
        put("Asia/Jerusalem", 31.77, 35.21);
        put("Asia/Beirut", 33.89, 35.50);
        put("Asia/Damascus", 33.51, 36.29);
        put("Asia/Amman", 31.95, 35.93);
        put("Asia/Baku", 40.41, 49.87);
        put("Asia/Tbilisi", 41.72, 44.79);
        put("Asia/Yerevan", 40.18, 44.51);
        put("Asia/Istanbul", 41.01, 28.98);
        // 欧洲
        put("Europe/London", 51.51, -0.13);
        put("Europe/Dublin", 53.35, -6.26);
        put("Europe/Lisbon", 38.72, -9.14);
        put("Europe/Madrid", 40.42, -3.70);
        put("Europe/Paris", 48.86, 2.35);
        put("Europe/Brussels", 50.85, 4.35);
        put("Europe/Amsterdam", 52.37, 4.90);
        put("Europe/Berlin", 52.52, 13.40);
        put("Europe/Zurich", 47.38, 8.54);
        put("Europe/Vienna", 48.21, 16.37);
        put("Europe/Rome", 41.90, 12.50);
        put("Europe/Prague", 50.08, 14.44);
        put("Europe/Warsaw", 52.23, 21.01);
        put("Europe/Budapest", 47.50, 19.04);
        put("Europe/Athens", 37.98, 23.73);
        put("Europe/Bucharest", 44.43, 26.10);
        put("Europe/Sofia", 42.70, 23.32);
        put("Europe/Belgrade", 44.79, 20.45);
        put("Europe/Zagreb", 45.81, 15.98);
        put("Europe/Stockholm", 59.33, 18.07);
        put("Europe/Oslo", 59.91, 10.75);
        put("Europe/Copenhagen", 55.68, 12.57);
        put("Europe/Helsinki", 60.17, 24.94);
        put("Europe/Riga", 56.95, 24.11);
        put("Europe/Vilnius", 54.69, 25.28);
        put("Europe/Tallinn", 59.44, 24.75);
        put("Europe/Kyiv", 50.45, 30.52);
        put("Europe/Kiev", 50.45, 30.52);
        put("Europe/Minsk", 53.90, 27.57);
        put("Europe/Moscow", 55.76, 37.62);
        put("Europe/Samara", 53.20, 50.15);
        put("Europe/Yekaterinburg", 56.84, 60.61);
        put("Europe/Novosibirsk", 55.03, 82.92);
        put("Europe/Krasnoyarsk", 56.01, 92.87);
        put("Europe/Irkutsk", 52.29, 104.30);
        put("Europe/Vladivostok", 43.12, 131.89);
        put("Europe/Magadan", 59.56, 150.80);
        put("Europe/Kamchatka", 53.02, 158.65);
        // 非洲
        put("Africa/Cairo", 30.04, 31.24);
        put("Africa/Tripoli", 32.89, 13.19);
        put("Africa/Tunis", 36.81, 10.18);
        put("Africa/Algiers", 36.75, 3.06);
        put("Africa/Casablanca", 33.57, -7.59);
        put("Africa/Nouakchott", 18.08, -15.98);
        put("Africa/Dakar", 14.72, -17.47);
        put("Africa/Accra", 5.60, -0.19);
        put("Africa/Lagos", 6.52, 3.38);
        put("Africa/Kinshasa", -4.44, 15.27);
        put("Africa/Luanda", -8.84, 13.23);
        put("Africa/Khartoum", 15.50, 32.56);
        put("Africa/Addis_Ababa", 9.03, 38.74);
        put("Africa/Nairobi", -1.29, 36.82);
        put("Africa/Dar_es_Salaam", -6.79, 39.21);
        put("Africa/Kampala", 0.35, 32.58);
        put("Africa/Lusaka", -15.39, 28.32);
        put("Africa/Harare", -17.83, 31.05);
        put("Africa/Maputo", -25.97, 32.57);
        put("Africa/Johannesburg", -26.20, 28.05);
        put("Africa/Windhoek", -22.56, 17.08);
        put("Africa/Gaborone", -24.63, 25.90);
        put("Africa/Antananarivo", -18.88, 47.51);
        // 北美
        put("America/New_York", 40.71, -74.01);
        put("America/Toronto", 43.65, -79.38);
        put("America/Montreal", 45.50, -73.57);
        put("America/Chicago", 41.88, -87.63);
        put("America/Denver", 39.74, -104.99);
        put("America/Phoenix", 33.45, -112.07);
        put("America/Los_Angeles", 34.05, -118.24);
        put("America/Vancouver", 49.28, -123.12);
        put("America/Anchorage", 61.22, -149.90);
        put("America/Honolulu", 21.31, -157.86);
        put("America/Edmonton", 53.55, -113.49);
        put("America/Winnipeg", 49.90, -97.14);
        put("America/Halifax", 44.65, -63.58);
        put("America/St_Johns", 47.56, -52.71);
        put("America/Mexico_City", 19.43, -99.13);
        put("America/Monterrey", 25.69, -100.32);
        put("America/Tijuana", 32.51, -117.04);
        put("America/Guatemala", 14.63, -90.51);
        put("America/Costa_Rica", 9.93, -84.08);
        put("America/Panama", 8.98, -79.52);
        put("America/Havana", 23.11, -82.37);
        put("America/Santo_Domingo", 18.49, -69.93);
        put("America/Puerto_Rico", 18.47, -66.11);
        put("America/Jamaica", 18.00, -76.79);
        // 南美
        put("America/Bogota", 4.71, -74.07);
        put("America/Caracas", 10.48, -66.90);
        put("America/Lima", -12.05, -77.04);
        put("America/Guayaquil", -2.17, -79.92);
        put("America/La_Paz", -16.49, -68.12);
        put("America/Santiago", -33.45, -70.67);
        put("America/Argentina/Buenos_Aires", -34.60, -58.38);
        put("America/Buenos_Aires", -34.60, -58.38);
        put("America/Montevideo", -34.90, -56.16);
        put("America/Asuncion", -25.26, -57.58);
        put("America/Sao_Paulo", -23.55, -46.63);
        put("America/Bahia", -12.97, -38.50);
        put("America/Manaus", -3.12, -60.02);
        put("America/Fortaleza", -3.73, -38.53);
        put("America/Belem", -1.46, -48.49);
        put("America/Recife", -8.05, -34.88);
        put("America/Porto_Velho", -8.76, -63.90);
        // 大洋洲
        put("Australia/Sydney", -33.87, 151.21);
        put("Australia/Melbourne", -37.81, 144.96);
        put("Australia/Brisbane", -27.47, 153.03);
        put("Australia/Perth", -31.95, 115.86);
        put("Australia/Adelaide", -34.93, 138.60);
        put("Australia/Darwin", -12.46, 130.84);
        put("Australia/Hobart", -42.88, 147.33);
        put("Pacific/Auckland", -36.85, 174.76);
        put("Pacific/Wellington", -41.29, 174.78);
        put("Pacific/Fiji", -18.14, 178.44);
        put("Pacific/Port_Moresby", -9.44, 147.18);
        put("Pacific/Noumea", -22.28, 166.46);
        put("Pacific/Tahiti", -17.53, -149.57);
        put("Pacific/Guam", 13.44, 144.79);
        put("Pacific/Midway", 28.21, -177.37);
        // UTC / 其他常见别名
        put("UTC", 51.48, 0.0);
        put("GMT", 51.48, 0.0);
        put("Etc/UTC", 51.48, 0.0);
        put("Etc/GMT", 51.48, 0.0);
    }

    /** 调试用：当前时区与日出日落（本地 HH:mm），写入日志便于排查。 */
    static String debugInfo(long nowMs, Context ctx) {
        try {
            TimeZone tz = TimeZone.getDefault();
            Sun sun = sunFor(nowMs, tz, ctx);
            if (sun.polarDay) return String.format(Locale.US, "tz=%s polarDay", tz.getID());
            if (sun.polarNight) return String.format(Locale.US, "tz=%s polarNight", tz.getID());
            return String.format(Locale.US, "tz=%s sunrise=%02d:%02d sunset=%02d:%02d",
                    tz.getID(), sun.riseMin / 60, sun.riseMin % 60, sun.setMin / 60, sun.setMin % 60);
        } catch (Throwable t) {
            return "sun debug failed: " + t;
        }
    }
}
