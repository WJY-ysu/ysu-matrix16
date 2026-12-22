package cn.ysu.matrix;

import android.content.Context;
import android.graphics.*;
import android.view.View;

final class LedView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private short[] rows;
    LedView(Context c){super(c);}
    void show(short[] data){rows=data;invalidate();}
    @Override protected void onDraw(Canvas canvas){
        float unit=Math.min(getWidth(),getHeight())/16.5f;
        for(int y=0;y<16;y++)for(int x=0;x<16;x++){
            float cx=getWidth()/2f+(x-7.5f)*unit,cy=getHeight()/2f+(y-7.5f)*unit;
            boolean on=rows!=null && (rows[y]&(1<<x))!=0;
            if(on){
                paint.setColor(0x44ff492d);canvas.drawCircle(cx,cy,unit*.64f,paint);
            }
            paint.setColor(on?0xffff7752:0xff344543);
            canvas.drawCircle(cx,cy,unit*(on?.39f:.31f),paint);
        }
    }
}
