package cn.suiwen.mobile;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;

/** A single wrapped panel for one spoken passage. Width is stable during streaming. */
final class DialogueBox extends ReplacementSpan {
    private final StaticLayout lines;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int width, height, inset, gap;
    private final float radius, pixel;

    DialogueBox(String speech, int available, TextPaint base) {
        float dp = base.density;
        pixel = Math.max(1f,dp*.65f);
        radius = 15*dp;
        width = Math.max(1,available-1);
        inset = Math.round(12*dp);
        gap = Math.round(4*dp);
        TextPaint ink = new TextPaint();
        ink.set(base);
        ink.setColor(MainActivity.INK);
        lines = StaticLayout.Builder.obtain(speech,0,speech.length(),ink,Math.max(1,width-2*inset))
                .setIncludePad(false).setLineSpacing(4*dp,1.04f)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).build();
        height = lines.getHeight()+2*(inset+gap);
    }

    @Override public int getSize(Paint paint,CharSequence text,int start,int end,Paint.FontMetricsInt fm) {
        if(fm!=null) {
            fm.top=fm.ascent=-height;
            fm.descent=fm.bottom=0;
        }
        return width;
    }

    @Override public void draw(Canvas canvas,CharSequence text,int start,int end,
                               float x,int top,int y,int bottom,Paint paint) {
        canvas.save();
        canvas.translate(x,y-height);
        fill.setColor(0x10000000);
        canvas.drawRoundRect(pixel,gap+2*pixel,width-pixel,height-gap+2*pixel,radius,radius,fill);
        fill.setColor(0xffe3e6e5);
        canvas.drawRoundRect(0,gap,width,height-gap,radius,radius,fill);
        fill.setColor(0xfff3f4f4);
        canvas.drawRoundRect(pixel,gap+pixel,width-pixel,height-gap-pixel,radius-pixel,radius-pixel,fill);
        canvas.translate(inset,inset+gap);
        lines.draw(canvas);
        canvas.restore();
    }
}
