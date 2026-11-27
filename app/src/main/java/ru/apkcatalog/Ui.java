package ru.apkcatalog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** Small native UI toolkit; no network fonts, web views or third-party runtime. */
final class Ui {
    static final int BG = Color.rgb(13, 19, 27), SURFACE = Color.rgb(23, 32, 44),
        RAISED = Color.rgb(30, 42, 56), LINE = Color.rgb(45, 60, 77),
        TEXT = Color.rgb(238, 244, 250), MUTED = Color.rgb(160, 177, 195),
        ACCENT = Color.rgb(131, 229, 208), INK = Color.rgb(12, 43, 40);
    static int dp(Context c, float value) { return Math.round(value * c.getResources().getDisplayMetrics().density); }
    static GradientDrawable shape(Context c, int color, int radius, int border) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(c, radius));
        if (border != 0) d.setStroke(dp(c, 1), border); return d;
    }
    static RippleDrawable touch(Context c, int color, int radius, int border) {
        return new RippleDrawable(ColorStateList.valueOf(0x2683E5D0), shape(c, color, radius, border), shape(c, Color.WHITE, radius, 0));
    }
    static TextView text(Context c, String value, int size, int color, boolean bold) {
        TextView t = new TextView(c); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setFontFeatureSettings("kern"); if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); return t;
    }
    static ImageButton icon(Context c, String kind, String description, View.OnClickListener action) {
        ImageButton b = new ImageButton(c); b.setImageDrawable(new Symbol(kind, MUTED));
        b.setBackground(touch(c, Color.TRANSPARENT, 14, 0)); b.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12));
        b.setContentDescription(description); b.setTooltipText(description); b.setOnClickListener(action);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48))); return b;
    }
    static final class Symbol extends Drawable {
        private final String kind; private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Symbol(String kind, int color) { this.kind = kind; p.setColor(color); p.setStrokeWidth(1.8f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); }
        private void line(Canvas c, float a, float b, float x, float y) { c.drawLine(a,b,x,y,p); }
        @Override public void draw(Canvas canvas) {
            canvas.save(); Rect b = getBounds(); canvas.translate(b.left, b.top); canvas.scale(b.width()/24f, b.height()/24f); p.setStyle(Paint.Style.STROKE);
            switch (kind) {
                case "search": canvas.drawCircle(10.5f,10.5f,6.5f,p); line(canvas,15.5f,15.5f,21,21); break;
                case "close": line(canvas,6,6,18,18); line(canvas,18,6,6,18); break;
                case "refresh": canvas.drawArc(4,4,20,20,40,285,false,p); line(canvas,20,4,20,9); line(canvas,15,9,20,9); break;
                case "settings":
                    canvas.drawCircle(12,12,6,p); canvas.drawCircle(12,12,2,p);
                    for (int i=0;i<8;i++) { double a=i*Math.PI/4; line(canvas,12+(float)Math.cos(a)*8,12+(float)Math.sin(a)*8,12+(float)Math.cos(a)*10,12+(float)Math.sin(a)*10); } break;
                case "folder":
                    Path f=new Path(); f.moveTo(3,7); f.lineTo(3,19); f.quadTo(3,20,5,20); f.lineTo(19,20); f.quadTo(21,20,21,18); f.lineTo(21,8); f.lineTo(12,8); f.lineTo(10,5); f.lineTo(5,5); f.quadTo(3,5,3,7); canvas.drawPath(f,p); break;
                case "download": line(canvas,12,3,12,15); line(canvas,7,10,12,15); line(canvas,17,10,12,15); line(canvas,4,16,4,21); line(canvas,4,21,20,21); line(canvas,20,21,20,16); break;
                case "sort": line(canvas,7,4,7,20); line(canvas,3,8,7,4); line(canvas,11,8,7,4); line(canvas,17,4,17,20); line(canvas,13,16,17,20); line(canvas,21,16,17,20); break;
                case "more": p.setStyle(Paint.Style.FILL); for (int y=5;y<=19;y+=7) canvas.drawCircle(12,y,1.7f,p); break;
                case "chevron": line(canvas,9,6,15,12); line(canvas,9,18,15,12); break;
                case "check": line(canvas,5,12,10,17); line(canvas,10,17,20,7); break;
                case "stop": canvas.drawRoundRect(5,5,19,19,3,3,p); break;
                default:
                    for (int x=4;x<=14;x+=10) for (int y=4;y<=14;y+=10) canvas.drawRoundRect(x,y,x+6,y+6,1.5f,1.5f,p);
            }
            canvas.restore();
        }
        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return 24; }
        @Override public int getIntrinsicHeight() { return 24; }
    }
}
