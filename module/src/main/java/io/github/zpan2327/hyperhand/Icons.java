package io.github.zpan2327.hyperhand;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * 图标：Google Material Symbols（Rounded）官方矢量路径，Apache-2.0。
 * viewBox 0 -960 960 960，fill 渲染——和 SonyPods/KernelSU 里
 * Compose material-icons 的视觉一致，不再手绘近似。
 * stroke 参数仅为兼容旧调用保留。
 */
final class Icons {

    static final int HOME     = 0;   // home
    static final int GEAR     = 1;   // settings
    static final int INFO     = 2;   // info
    static final int REFRESH  = 3;   // refresh
    static final int CHEVRON  = 4;   // chevron_right
    static final int CHECK    = 5;   // check
    static final int SWIPE    = 6;   // swipe
    static final int BLUR     = 7;   // blur_on
    static final int CURVE    = 8;   // show_chart
    static final int SHIELD   = 9;   // security
    static final int BUG      = 10;   // bug_report
    static final int CODE     = 11;   // code
    static final int BOOK     = 12;   // menu_book
    static final int DOC      = 13;   // description
    static final int PHONE    = 14;   // smartphone
    static final int USER     = 15;   // person
    static final int BOLT     = 16;   // bolt
    static final int CLOSE    = 17;   // close
    static final int TUNE     = 18;   // tune
    static final int GRID     = 19;   // apps
    static final int HAND     = 20;   // front_hand
    static final int RESTART  = 21;   // restart_alt

    /**
     * 960 viewBox 的 Material Symbols 填充路径。
     *
     * <p>包内可见（不是 private）：Compose 迁移期由 {@code HyperIcons.kt} 直接读取这些字符串
     * 构造 {@code ImageVector}，避免同一批图标数据在 Java 与 Kotlin 里各存一份、日后不同步。
     * 路径本身是 Android 坐标系（y 向下），与 {@link #draw} 里的 {@code canvas.scale(size/960)}
     * 一致，不额外翻转。
     */
    static final String[] PATHS = {
            "M240-200h120v-200q0-17 11.5-28.5T400-440h160q17 0 28.5 11.5T600-400v200h120v-360L480-740 240-560v360Zm-80 0v-360q0-19 8.5-36t23.5-28l240-180q21-16 48-16t48 16l240 180q15 11 23.5 28t8.5 36v360q0 33-23.5 56.5T720-120H560q-17 0-28.5-11.5T520-160v-200h-80v200q0 17-11.5 28.5T400-120H240q-33 0-56.5-23.5T160-200Zm320-270Z",
            "M433-80q-27 0-46.5-18T363-142l-9-66q-13-5-24.5-12T307-235l-62 26q-25 11-50 2t-39-32l-47-82q-14-23-8-49t27-43l53-40q-1-7-1-13.5v-27q0-6.5 1-13.5l-53-40q-21-17-27-43t8-49l47-82q14-23 39-32t50 2l62 26q11-8 23-15t24-12l9-66q4-26 23.5-44t46.5-18h94q27 0 46.5 18t23.5 44l9 66q13 5 24.5 12t22.5 15l62-26q25-11 50-2t39 32l47 82q14 23 8 49t-27 43l-53 40q1 7 1 13.5v27q0 6.5-2 13.5l53 40q21 17 27 43t-8 49l-48 82q-14 23-39 32t-50-2l-60-26q-11 8-23 15t-24 12l-9 66q-4 26-23.5 44T527-80h-94Zm7-80h79l14-106q31-8 57.5-23.5T639-327l99 41 39-68-86-65q5-14 7-29.5t2-31.5q0-16-2-31.5t-7-29.5l86-65-39-68-99 42q-22-23-48.5-38.5T533-694l-13-106h-79l-14 106q-31 8-57.5 23.5T321-633l-99-41-39 68 86 64q-5 15-7 30t-2 32q0 16 2 31t7 30l-86 65 39 68 99-42q22 23 48.5 38.5T427-266l13 106Zm42-180q58 0 99-41t41-99q0-58-41-99t-99-41q-59 0-99.5 41T342-480q0 58 40.5 99t99.5 41Zm-2-140Z",
            "M480-280q17 0 28.5-11.5T520-320v-160q0-17-11.5-28.5T480-520q-17 0-28.5 11.5T440-480v160q0 17 11.5 28.5T480-280Zm0-320q17 0 28.5-11.5T520-640q0-17-11.5-28.5T480-680q-17 0-28.5 11.5T440-640q0 17 11.5 28.5T480-600Zm0 520q-83 0-156-31.5T197-197q-54-54-85.5-127T80-480q0-83 31.5-156T197-763q54-54 127-85.5T480-880q83 0 156 31.5T763-763q54 54 85.5 127T880-480q0 83-31.5 156T763-197q-54 54-127 85.5T480-80Zm0-80q134 0 227-93t93-227q0-134-93-227t-227-93q-134 0-227 93t-93 227q0 134 93 227t227 93Zm0-320Z",
            "M480-160q-134 0-227-93t-93-227q0-134 93-227t227-93q69 0 132 28.5T720-690v-70q0-17 11.5-28.5T760-800q17 0 28.5 11.5T800-760v200q0 17-11.5 28.5T760-520H560q-17 0-28.5-11.5T520-560q0-17 11.5-28.5T560-600h128q-32-56-87.5-88T480-720q-100 0-170 70t-70 170q0 100 70 170t170 70q68 0 124.5-34.5T692-367q8-14 22.5-19.5t29.5-.5q16 5 23 21t-1 30q-41 80-117 128t-169 48Z",
            "M504-480 348-636q-11-11-11-28t11-28q11-11 28-11t28 11l184 184q6 6 8.5 13t2.5 15q0 8-2.5 15t-8.5 13L404-268q-11 11-28 11t-28-11q-11-11-11-28t11-28l156-156Z",
            "m382-354 339-339q12-12 28-12t28 12q12 12 12 28.5T777-636L410-268q-12 12-28 12t-28-12L182-440q-12-12-11.5-28.5T183-497q12-12 28.5-12t28.5 12l142 143Z",
            "M480-860q-88 0-169 31t-147 89h86q13 0 21.5 8.5T280-710q0 13-8.5 21.5T250-680H120q-17 0-28.5-11.5T80-720v-130q0-13 8.5-21.5T110-880q13 0 21.5 8.5T140-850v51q72-59 159-90t181-31q94 0 181 31t159 90v-51q0-13 8.5-21.5T850-880q13 0 21.5 8.5T880-850v130q0 17-11.5 28.5T840-680H710q-13 0-21.5-8.5T680-710q0-13 8.5-21.5T710-740h86q-66-58-147-89t-169-31Zm-7 780q-24 0-46-9t-39-26L212-292q-11-11-11.5-27.5T211-348l3-3q16-16 37.5-21.5t42.5.5l66 19v-327q0-17 11.5-28.5T400-720q17 0 28.5 11.5T440-680v380q0 20-16 32t-35 7l-46-13 102 102q5 5 12.5 8.5T473-160h167q33 0 56.5-23.5T720-240v-160q0-17 11.5-28.5T760-440q17 0 28.5 11.5T800-400v160q0 66-47 113T640-80H473Zm47-480q17 0 28.5 11.5T560-520v120q0 17-11.5 28.5T520-360q-17 0-28.5-11.5T480-400v-120q0-17 11.5-28.5T520-560Zm120 40q17 0 28.5 11.5T680-480v80q0 17-11.5 28.5T640-360q-17 0-28.5-11.5T600-400v-80q0-17 11.5-28.5T640-520Zm-69 240Z",
            "M120-380q-8 0-14-6t-6-14q0-8 6-14t14-6q8 0 14 6t6 14q0 8-6 14t-14 6Zm0-160q-8 0-14-6t-6-14q0-8 6-14t14-6q8 0 14 6t6 14q0 8-6 14t-14 6Zm120 340q-17 0-28.5-11.5T200-240q0-17 11.5-28.5T240-280q17 0 28.5 11.5T280-240q0 17-11.5 28.5T240-200Zm0-160q-17 0-28.5-11.5T200-400q0-17 11.5-28.5T240-440q17 0 28.5 11.5T280-400q0 17-11.5 28.5T240-360Zm0-160q-17 0-28.5-11.5T200-560q0-17 11.5-28.5T240-600q17 0 28.5 11.5T280-560q0 17-11.5 28.5T240-520Zm0-160q-17 0-28.5-11.5T200-720q0-17 11.5-28.5T240-760q17 0 28.5 11.5T280-720q0 17-11.5 28.5T240-680Zm160 340q-25 0-42.5-17.5T340-400q0-25 17.5-42.5T400-460q25 0 42.5 17.5T460-400q0 25-17.5 42.5T400-340Zm0-160q-25 0-42.5-17.5T340-560q0-25 17.5-42.5T400-620q25 0 42.5 17.5T460-560q0 25-17.5 42.5T400-500Zm0 300q-17 0-28.5-11.5T360-240q0-17 11.5-28.5T400-280q17 0 28.5 11.5T440-240q0 17-11.5 28.5T400-200Zm0-480q-17 0-28.5-11.5T360-720q0-17 11.5-28.5T400-760q17 0 28.5 11.5T440-720q0 17-11.5 28.5T400-680Zm0 580q-8 0-14-6t-6-14q0-8 6-14t14-6q8 0 14 6t6 14q0 8-6 14t-14 6Zm0-720q-8 0-14-6t-6-14q0-8 6-14t14-6q8 0 14 6t6 14q0 8-6 14t-14 6Zm160 480q-25 0-42.5-17.5T500-400q0-25 17.5-42.5T560-460q25 0 42.5 17.5T620-400q0 25-17.5 42.5T560-340Zm0-160q-25 0-42.5-17.5T500-560q0-25 17.5-42.5T560-620q25 0 42.5 17.5T620-560q0 25-17.5 42.5T560-500Zm0 300q-17 0-28.5-11.5T520-240q0-17 11.5-28.5T560-280q17 0 28.5 11.5T600-240q0 17-11.5 28.5T560-200Zm0-480q-17 0-28.5-11.5T520-720q0-17 11.5-28.5T560-760q17 0 28.5 11.5T600-720q0 17-11.5 28.5T560-680Zm0 580q-8 0-14-6t-6-14q0-8 6-14t14-6q8 0 14 6t6 14q0 8-6 14t-14 6Zm0-720q-8 0-14-6t-6-14q0-8 6-14t14-6q8 0 14 6t6 14q0 8-6 14t-14 6Zm160 620q-17 0-28.5-11.5T680-240q0-17 11.5-28.5T720-280q17 0 28.5 11.5T760-240q0 17-11.5 28.5T720-200Zm0-160q-17 0-28.5-11.5T680-400q0-17 11.5-28.5T720-440q17 0 28.5 11.5T760-400q0 17-11.5 28.5T720-360Zm0-160q-17 0-28.5-11.5T680-560q0-17 11.5-28.5T720-600q17 0 28.5 11.5T760-560q0 17-11.5 28.5T720-520Zm0-160q-17 0-28.5-11.5T680-720q0-17 11.5-28.5T720-760q17 0 28.5 11.5T760-720q0 17-11.5 28.5T720-680Zm120 300q-8 0-14-6t-6-14q0-8 6-14t14-6q8 0 14 6t6 14q0 8-6 14t-14 6Zm0-160q-8 0-14-6t-6-14q0-8 6-14t14-6q8 0 14 6t6 14q0 8-6 14t-14 6Z",
            "M110-250q-13-13-13-30t13-30l213-213q23-23 57-23t57 23l103 103 256-289q11-13 28.5-13t29.5 12q11 11 11.5 26.5T855-656L596-364q-23 26-57 27.5T480-360L380-460 170-250q-13 13-30 13t-30-13Z",
            "M480-164q97-30 162-118.5T718-480H480v-315l-240 90v207q0 7 2 18h238v316Zm0 80q-7 0-13-1t-12-3q-135-45-215-166.5T160-516v-189q0-25 14.5-45t37.5-29l240-90q14-5 28-5t28 5l240 90q23 9 37.5 29t14.5 45v189q0 140-80 261.5T505-88q-6 2-12 3t-13 1Z",
            "M480-120q-65 0-120.5-32T272-240h-72q-17 0-28.5-11.5T160-280q0-17 11.5-28.5T200-320h44q-3-20-3.5-40t-.5-40h-40q-17 0-28.5-11.5T160-440q0-17 11.5-28.5T200-480h40q0-20 .5-40t3.5-40h-44q-17 0-28.5-11.5T160-600q0-17 11.5-28.5T200-640h72q14-23 31.5-43t40.5-35l-37-38q-11-11-11-27.5t12-28.5q11-11 28-11t28 11l58 58q28-9 57-9t57 9l60-59q11-11 27.5-11t28.5 12q11 11 11 28t-11 28l-38 38q23 15 41.5 34.5T688-640h72q17 0 28.5 11.5T800-600q0 17-11.5 28.5T760-560h-44q3 20 3.5 40t.5 40h40q17 0 28.5 11.5T800-440q0 17-11.5 28.5T760-400h-40q0 20-.5 40t-3.5 40h44q17 0 28.5 11.5T800-280q0 17-11.5 28.5T760-240h-72q-32 56-87.5 88T480-120Zm0-80q66 0 113-47t47-113v-160q0-66-47-113t-113-47q-66 0-113 47t-47 113v160q0 66 47 113t113 47Zm-40-120h80q17 0 28.5-11.5T560-360q0-17-11.5-28.5T520-400h-80q-17 0-28.5 11.5T400-360q0 17 11.5 28.5T440-320Zm0-160h80q17 0 28.5-11.5T560-520q0-17-11.5-28.5T520-560h-80q-17 0-28.5 11.5T400-520q0 17 11.5 28.5T440-480Zm40 40Z",
            "m193-479 155 155q11 11 11 28t-11 28q-11 11-28 11t-28-11L108-452q-6-6-8.5-13T97-480q0-8 2.5-15t8.5-13l184-184q12-12 28.5-12t28.5 12q12 12 12 28.5T349-635L193-479Zm574-2L612-636q-11-11-11-28t11-28q11-11 28-11t28 11l184 184q6 6 8.5 13t2.5 15q0 8-2.5 15t-8.5 13L668-268q-12 12-28 11.5T612-269q-12-12-12-28.5t12-28.5l155-155Z",
            "M260-320q47 0 91.5 10.5T440-278v-394q-41-24-87-36t-93-12q-36 0-71.5 7T120-692v396q35-12 69.5-18t70.5-6Zm260 42q44-21 88.5-31.5T700-320q36 0 70.5 6t69.5 18v-396q-33-14-68.5-21t-71.5-7q-47 0-93 12t-87 36v394Zm-40 97q-14 0-26.5-3.5T430-194q-39-23-82-34.5T260-240q-42 0-82.5 11T100-198q-21 11-40.5-1T40-234v-482q0-11 5.5-21T62-752q46-24 96-36t102-12q58 0 113.5 15T480-740q51-30 106.5-45T700-800q52 0 102 12t96 36q11 5 16.5 15t5.5 21v482q0 23-19.5 35t-40.5 1q-37-20-77.5-31T700-240q-45 0-88 11.5T530-194q-11 6-23.5 9.5T480-181ZM280-494Zm280-115q0-9 6.5-18.5T581-640q29-10 58-15t61-5q20 0 39.5 2.5T778-651q9 2 15.5 10t6.5 18q0 17-11 25t-28 4q-14-3-29.5-4.5T700-600q-26 0-51 5t-48 13q-18 7-29.5-1T560-609Zm0 220q0-9 6.5-18.5T581-420q29-10 58-15t61-5q20 0 39.5 2.5T778-431q9 2 15.5 10t6.5 18q0 17-11 25t-28 4q-14-3-29.5-4.5T700-380q-26 0-51 4.5T601-363q-18 7-29.5-.5T560-389Zm0-110q0-9 6.5-18.5T581-530q29-10 58-15t61-5q20 0 39.5 2.5T778-541q9 2 15.5 10t6.5 18q0 17-11 25t-28 4q-14-3-29.5-4.5T700-490q-26 0-51 5t-48 13q-18 7-29.5-1T560-499Z",
            "M360-240h240q17 0 28.5-11.5T640-280q0-17-11.5-28.5T600-320H360q-17 0-28.5 11.5T320-280q0 17 11.5 28.5T360-240Zm0-160h240q17 0 28.5-11.5T640-440q0-17-11.5-28.5T600-480H360q-17 0-28.5 11.5T320-440q0 17 11.5 28.5T360-400ZM240-80q-33 0-56.5-23.5T160-160v-640q0-33 23.5-56.5T240-880h287q16 0 30.5 6t25.5 17l194 194q11 11 17 25.5t6 30.5v447q0 33-23.5 56.5T720-80H240Zm280-560v-160H240v640h480v-440H560q-17 0-28.5-11.5T520-640ZM240-800v200-200 640-640Z",
            "M280-40q-33 0-56.5-23.5T200-120v-720q0-33 23.5-56.5T280-920h400q33 0 56.5 23.5T760-840v720q0 33-23.5 56.5T680-40H280Zm0-120v40h400v-40H280Zm0-80h400v-480H280v480Zm0-560h400v-40H280v40Zm0 0v-40 40Zm0 640v40-40Z",
            "M480-480q-66 0-113-47t-47-113q0-66 47-113t113-47q66 0 113 47t47 113q0 66-47 113t-113 47ZM160-240v-32q0-34 17.5-62.5T224-378q62-31 126-46.5T480-440q66 0 130 15.5T736-378q29 15 46.5 43.5T800-272v32q0 33-23.5 56.5T720-160H240q-33 0-56.5-23.5T160-240Zm80 0h480v-32q0-11-5.5-20T700-306q-54-27-109-40.5T480-360q-56 0-111 13.5T260-306q-9 5-14.5 14t-5.5 20v32Zm240-320q33 0 56.5-23.5T560-640q0-33-23.5-56.5T480-720q-33 0-56.5 23.5T400-640q0 33 23.5 56.5T480-560Zm0-80Zm0 400Z",
            "m422-232 207-248H469l29-227-185 267h139l-30 208Zm-62-128H236q-24 0-35.5-21.5T203-423l299-430q10-14 26-19.5t33 .5q17 6 25 21t6 32l-32 259h155q26 0 36.5 23t-6.5 43L416-100q-11 13-27 17t-31-3q-15-7-23.5-21.5T328-139l32-221Zm111-110Z",
            "M480-424 284-228q-11 11-28 11t-28-11q-11-11-11-28t11-28l196-196-196-196q-11-11-11-28t11-28q11-11 28-11t28 11l196 196 196-196q11-11 28-11t28 11q11 11 11 28t-11 28L536-480l196 196q11 11 11 28t-11 28q-11 11-28 11t-28-11L480-424Z",
            "M480-120q-17 0-28.5-11.5T440-160v-160q0-17 11.5-28.5T480-360q17 0 28.5 11.5T520-320v40h280q17 0 28.5 11.5T840-240q0 17-11.5 28.5T800-200H520v40q0 17-11.5 28.5T480-120Zm-320-80q-17 0-28.5-11.5T120-240q0-17 11.5-28.5T160-280h160q17 0 28.5 11.5T360-240q0 17-11.5 28.5T320-200H160Zm160-160q-17 0-28.5-11.5T280-400v-40H160q-17 0-28.5-11.5T120-480q0-17 11.5-28.5T160-520h120v-40q0-17 11.5-28.5T320-600q17 0 28.5 11.5T360-560v160q0 17-11.5 28.5T320-360Zm160-80q-17 0-28.5-11.5T440-480q0-17 11.5-28.5T480-520h320q17 0 28.5 11.5T840-480q0 17-11.5 28.5T800-440H480Zm160-160q-17 0-28.5-11.5T600-640v-160q0-17 11.5-28.5T640-840q17 0 28.5 11.5T680-800v40h120q17 0 28.5 11.5T840-720q0 17-11.5 28.5T800-680H680v40q0 17-11.5 28.5T640-600Zm-480-80q-17 0-28.5-11.5T120-720q0-17 11.5-28.5T160-760h320q17 0 28.5 11.5T520-720q0 17-11.5 28.5T480-680H160Z",
            "M240-160q-33 0-56.5-23.5T160-240q0-33 23.5-56.5T240-320q33 0 56.5 23.5T320-240q0 33-23.5 56.5T240-160Zm240 0q-33 0-56.5-23.5T400-240q0-33 23.5-56.5T480-320q33 0 56.5 23.5T560-240q0 33-23.5 56.5T480-160Zm240 0q-33 0-56.5-23.5T640-240q0-33 23.5-56.5T720-320q33 0 56.5 23.5T800-240q0 33-23.5 56.5T720-160ZM240-400q-33 0-56.5-23.5T160-480q0-33 23.5-56.5T240-560q33 0 56.5 23.5T320-480q0 33-23.5 56.5T240-400Zm240 0q-33 0-56.5-23.5T400-480q0-33 23.5-56.5T480-560q33 0 56.5 23.5T560-480q0 33-23.5 56.5T480-400Zm240 0q-33 0-56.5-23.5T640-480q0-33 23.5-56.5T720-560q33 0 56.5 23.5T800-480q0 33-23.5 56.5T720-400ZM240-640q-33 0-56.5-23.5T160-720q0-33 23.5-56.5T240-800q33 0 56.5 23.5T320-720q0 33-23.5 56.5T240-640Zm240 0q-33 0-56.5-23.5T400-720q0-33 23.5-56.5T480-800q33 0 56.5 23.5T560-720q0 33-23.5 56.5T480-640Zm240 0q-33 0-56.5-23.5T640-720q0-33 23.5-56.5T720-800q33 0 56.5 23.5T800-720q0 33-23.5 56.5T720-640Z",
            "M520-920q17 0 28.5 11.5T560-880v360q0 17-11.5 28.5T520-480q-17 0-28.5-11.5T480-520v-360q0-17 11.5-28.5T520-920Zm-160 40q17 0 28.5 11.5T400-840v320q0 17-11.5 28.5T360-480q-17 0-28.5-11.5T320-520v-320q0-17 11.5-28.5T360-880ZM500-40q-142 0-241-99t-99-241v-380q0-17 11.5-28.5T200-800q17 0 28.5 11.5T240-760v380q0 109 75.5 184.5T500-120q109 0 184.5-75.5T760-380v-140q-17 0-28.5 11.5T720-480v120q0 17-11.5 28.5T680-320h-80q-33 0-56.5 23.5T520-240v40q0 17-11.5 28.5T480-160q-17 0-28.5-11.5T440-200v-40q0-66 47-113t113-47h40v-400q0-17 11.5-28.5T680-840q17 0 28.5 11.5T720-800v207q10-3 19.5-5t20.5-2h40q17 0 28.5 11.5T840-560v180q0 142-99 241T500-40Zm40-320Z",
            "M393-132q-103-29-168-113.5T160-440q0-57 19-108.5t54-94.5q11-12 27-12.5t29 12.5q11 11 11.5 27T290-586q-24 31-37 68t-13 78q0 81 47.5 144.5T410-209q13 4 21.5 15t8.5 24q0 20-14 31.5t-33 6.5Zm174 0q-19 5-33-7t-14-32q0-12 8.5-23t21.5-15q75-24 122.5-87T720-440q0-100-70-170t-170-70h-3l16 16q11 11 11 28t-11 28q-11 11-28 11t-28-11l-84-84q-6-6-8.5-13t-2.5-15q0-8 2.5-15t8.5-13l84-84q11-11 28-11t28 11q11 11 11 28t-11 28l-16 16h3q134 0 227 93t93 227q0 109-65 194T567-132Z",
    };

    /**
     * MIUIX {@code MiuixIcons.Basic.ArrowUpDown} 的原始矢量路径（viewBox 10×16，y 向下），
     * 逐字复制自 miuix-ui 的 ArrowUpDown.kt。MIUIX 所有「选择类」设置行右侧都用这个
     * 上下双箭头（DropdownArrowEndAction），而「跳转类」行才用 ArrowRight。
     */
    static final String PATH_UP_DOWN =
            "M2.397 4.7384 L4.5688 2.5665 L5.0075 2.1278 L5.4266 2.5469 L7.5985 4.7187 L8.531 5.6512 " +
            "C8.8282 5.9485 9.3102 5.9485 9.6075 5.6512 C9.9047 5.354 9.9047 4.872 9.6075 4.5747 " +
            "L8.675 3.6423 L6.5031 1.4704 L5.5706 0.5379 C5.3595 0.3267 5.0551 0.2656 4.7899 0.3544 " +
            "C4.6561 0.3855 4.5291 0.4532 4.4248 0.5575 L3.4924 1.49 L1.3205 3.6619 L0.388 4.5943 " +
            "C0.0907 4.8916 0.0907 5.3736 0.388 5.6708 C0.6853 5.9681 1.1672 5.9681 1.4645 5.6708 " +
            "L2.397 4.7384 Z " +
            "M2.397 11.257 L4.5688 13.4289 L5.0075 13.8675 L5.4266 13.4485 L7.5985 11.2766 L8.531 10.3441 " +
            "C8.8282 10.0468 9.3102 10.0468 9.6075 10.3441 C9.9047 10.6414 9.9047 11.1233 9.6075 11.4206 " +
            "L8.675 12.3531 L6.5031 14.525 L5.5706 15.4574 C5.3594 15.6686 5.0551 15.7298 4.7899 15.6409 " +
            "C4.6561 15.6098 4.5291 15.5421 4.4248 15.4378 L3.4924 14.5053 L1.3205 12.3335 L0.388 11.401 " +
            "C0.0907 11.1037 0.0907 10.6217 0.388 10.3245 C0.6853 10.0272 1.1672 10.0272 1.4645 10.3245 " +
            "L2.397 11.257 Z";

    /** MIUIX DropdownDefaults.ArrowSize = 10×16dp，非正方形，单独一个 View 保持原始比例。 */
    static android.view.View arrowUpDownView(Context c, int color) {
        return new ArrowUpDownView(c, color);
    }

    static final class ArrowUpDownView extends View {
        private final int color;
        private static Path cached;

        ArrowUpDownView(Context c, int color) {
            super(c);
            this.color = color;
            setLayoutParams(new android.view.ViewGroup.LayoutParams(
                    Theme.dp(c, 10), Theme.dp(c, 16)));
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(
                    resolveSize(Theme.dp(getContext(), 10), widthSpec),
                    resolveSize(Theme.dp(getContext(), 16), heightSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (cached == null) cached = parse(PATH_UP_DOWN);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.save();
            canvas.scale(getWidth() / 10f, getHeight() / 16f);
            canvas.drawPath(cached, paint);
            canvas.restore();
        }
    }

    private static final float VB = 960f;
    private static final Path[] CACHE = new Path[PATHS.length];
    private static final float[] CACHE_SIZE = new float[PATHS.length];

    static void draw(Canvas canvas, int kind, float left, float top, float size, int color, float stroke) {
        if (kind < 0 || kind >= PATHS.length || size <= 0f) return;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        float s = size / VB;
        canvas.save();
        canvas.translate(left, top);
        canvas.scale(s, s);
        canvas.translate(0f, VB);      // viewBox y: -960..0 → 画布 y: 0..960
        canvas.drawPath(path(kind, size), paint);
        canvas.restore();
    }

    /** 路径以 viewBox 原始坐标缓存，缩放交给 Canvas。 */
    private static Path path(int kind, float size) {
        synchronized (CACHE) {
            if (CACHE[kind] != null && CACHE_SIZE[kind] == size) return CACHE[kind];
            Path p = parse(PATHS[kind]);
            CACHE[kind] = p;
            CACHE_SIZE[kind] = size;
            return p;
        }
    }

    /**
     * 返回一个新的、已变换到 {@code (left, top, size)} 目标框的路径副本 ——
     * 供「图形当蒙版挖洞」这类需要 Path 本身（而不是画出来）的场景使用。
     * 变换与 {@link #draw} 的 Canvas 操作完全一致。
     */
    static Path glyph(int kind, float left, float top, float size) {
        Path out = new Path(path(kind, size));
        float s = size / VB;
        // 显式写出映射：x' = s·x + left，y' = s·(y + VB) + top
        // （等价于 draw() 的 translate(left,top) → scale(s) → translate(0,VB)）
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setValues(new float[] {
                s, 0f, left,
                0f, s, top + s * VB,
                0f, 0f, 1f,
        });
        out.transform(m);
        return out;
    }

    /** SVG path data → Path（viewBox 原始坐标）。支持 M/L/H/V/C/S/Q/T/Z，绝对与相对。 */
    private static Path parse(String d) {
        Path path = new Path();
        float[] n = new float[6];
        int i = 0, len = d.length();
        float cx = 0f, cy = 0f, sx = 0f, sy = 0f;
        float rx = 0f, ry = 0f;                 // 上一个三次/二次控制点（反射用）
        char cmd = 0;
        while (i < len) {
            char ch = d.charAt(i);
            if (Character.isWhitespace(ch) || ch == ',') { i++; continue; }
            if (Character.isLetter(ch)) { cmd = ch; i++; }
            boolean rel = Character.isLowerCase(cmd);
            switch (cmd) {
                case 'M': case 'm': {
                    i = num(d, i, n, 2);
                    cx = n[0] + (rel ? cx : 0f);
                    cy = n[1] + (rel ? cy : 0f);
                    path.moveTo(cx, cy);
                    sx = cx; sy = cy;
                    cmd = rel ? 'l' : 'L';      // 隐式后续 lineto
                    break;
                }
                case 'L': case 'l': {
                    i = num(d, i, n, 2);
                    cx = n[0] + (rel ? cx : 0f);
                    cy = n[1] + (rel ? cy : 0f);
                    path.lineTo(cx, cy);
                    break;
                }
                case 'H': case 'h': {
                    i = num(d, i, n, 1);
                    cx = n[0] + (rel ? cx : 0f);
                    path.lineTo(cx, cy);
                    break;
                }
                case 'V': case 'v': {
                    i = num(d, i, n, 1);
                    cy = n[0] + (rel ? cy : 0f);
                    path.lineTo(cx, cy);
                    break;
                }
                case 'C': case 'c': {
                    i = num(d, i, n, 6);
                    float x1 = n[0] + (rel ? cx : 0f), y1 = n[1] + (rel ? cy : 0f);
                    float x2 = n[2] + (rel ? cx : 0f), y2 = n[3] + (rel ? cy : 0f);
                    cx = n[4] + (rel ? cx : 0f); cy = n[5] + (rel ? cy : 0f);
                    path.cubicTo(x1, y1, x2, y2, cx, cy);
                    rx = x2; ry = y2;
                    break;
                }
                case 'S': case 's': {
                    i = num(d, i, n, 4);
                    float x1 = cx + cx - rx, y1 = cy + cy - ry;
                    float x2 = n[0] + (rel ? cx : 0f), y2 = n[1] + (rel ? cy : 0f);
                    cx = n[2] + (rel ? cx : 0f); cy = n[3] + (rel ? cy : 0f);
                    path.cubicTo(x1, y1, x2, y2, cx, cy);
                    rx = x2; ry = y2;
                    break;
                }
                case 'Q': case 'q': {
                    i = num(d, i, n, 4);
                    float x1 = n[0] + (rel ? cx : 0f), y1 = n[1] + (rel ? cy : 0f);
                    cx = n[2] + (rel ? cx : 0f); cy = n[3] + (rel ? cy : 0f);
                    path.quadTo(x1, y1, cx, cy);
                    rx = x1; ry = y1;
                    break;
                }
                case 'T': case 't': {
                    i = num(d, i, n, 2);
                    float x1 = cx + cx - rx, y1 = cy + cy - ry;
                    cx = n[0] + (rel ? cx : 0f); cy = n[1] + (rel ? cy : 0f);
                    path.quadTo(x1, y1, cx, cy);
                    rx = x1; ry = y1;
                    break;
                }
                case 'Z': case 'z': {
                    path.close();
                    cx = sx; cy = sy;
                    break;
                }
                default:
                    return path;
            }
        }
        return path;
    }

    /** 读 count 个数字：支持无分隔符（"10-20"）、小数、符号。 */
    private static int num(String d, int i, float[] out, int count) {
        int len = d.length();
        for (int k = 0; k < count; k++) {
            while (i < len && (Character.isWhitespace(d.charAt(i)) || d.charAt(i) == ',')) i++;
            int start = i;
            if (i < len && (d.charAt(i) == '-' || d.charAt(i) == '+')) i++;
            boolean dot = false;
            while (i < len) {
                char ch = d.charAt(i);
                if (ch >= '0' && ch <= '9') i++;
                else if (ch == '.' && !dot) { dot = true; i++; }
                else break;
            }
            out[k] = Float.parseFloat(d.substring(start, i));
        }
        return i;
    }

    static IconView view(Context c, int kind, float sizeDp, int color, float stroke) {
        return new IconView(c, kind, sizeDp, color);
    }

    static final class IconView extends View {
        private int kind;
        private int color;
        private final int sizePx;

        IconView(Context c, int kind, float sizeDp, int color) {
            super(c);
            this.kind = kind;
            this.color = color;
            sizePx = Theme.dp(c, Math.round(sizeDp));
            setLayoutParams(new android.view.ViewGroup.LayoutParams(sizePx, sizePx));
        }

        void setIconColor(int c) {
            color = c;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            // 固有尺寸 = 图标像素；resolveSize 正确处理 EXACTLY/AT_MOST/UNSPECIFIED，
            // 不会像 getDefaultSize 那样在 AT_MOST 下吞掉整个可用宽度。
            setMeasuredDimension(
                    resolveSize(sizePx, widthSpec),
                    resolveSize(sizePx, heightSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight());
            float x = (getWidth() - size) / 2f;
            float y = (getHeight() - size) / 2f;
            Icons.draw(canvas, kind, x, y, size, color, 0f);
        }
    }
}
