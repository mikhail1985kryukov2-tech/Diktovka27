package dev.diktovka27;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Translucent optical surfaces. Gradients are cached between layout changes. */
final class Glass extends Drawable {
    static final int SKY=0, ICE=1, BLUE=2, JADE=3, RECORD=4, NIGHT=5, AMBER=6, FROST=7;
    private static final Shader.TileMode CLAMP=Shader.TileMode.CLAMP;
    private final int kind;
    private final float d,radius;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
    private final RectF rect=new RectF();
    private final Path clipping=new Path();
    private Shader base,rim,highlight,shade;
    private final Path[] waves=new Path[3];
    private final Shader[] silk=new Shader[3];
    private final Shader[] haze=new Shader[3];
    private int alpha=255;
    Glass(int kind,float density,int corner){
        this.kind=kind;d=density;radius=corner*d;
    }
    private Shader line(float x,float y,float a,float b,int... colors){
        return new LinearGradient(x,y,a,b,colors,null,CLAMP);
    }
    @Override protected void onBoundsChange(Rect b) {
        float x=b.left,y=b.top,w=b.width(),h=b.height();
        if(w<=0||h<=0)return;
        if(kind==SKY){
            base=line(0,0,w,h,0xffdbecff,0xffc7ecff,0xffe6edff,0xffd5efff);
            haze[0]=new RadialGradient(w*.07f,h*.34f,.78f*w,0xb05ad8f9,0x005ad8f9,CLAMP);
            haze[1]=new RadialGradient(w*.98f,h*.55f,.81f*w,0xa6918af6,0x00918af6,CLAMP);
            haze[2]=new RadialGradient(w*.23f,h*.92f,.65f*w,0x94a9ffe9,0x00a9ffe9,CLAMP);
            for(int i=0;i<3;i++){
                Path a=waves[i]=new Path();
                if(i==0){a.moveTo(-.1f*w,h*.41f);a.cubicTo(.26f*w,h*.19f,.8f*w,.47f*h,1.15f*w,-.08f*h);
                    a.lineTo(1.2f*w,.17f*h);a.cubicTo(.62f*w,.61f*h,.37f*w,h*.28f,-.1f*w,h*.60f);}
                if(i==1){a.moveTo(-.13f*w,h*.8f);a.cubicTo(.35f*w,.54f*h,.64f*w,.93f*h,1.12f*w,.46f*h);
                    a.lineTo(1.16f*w,.9f*h);a.cubicTo(.55f*w,.62f*h,.51f*w,1.14f*h,-.13f*w,.96f*h);}
                if(i==2){a.moveTo(-.1f*w,1.12f*h);a.cubicTo(.11f*w,.89f*h,.64f*w,.91f*h,1.12f*w,.67f*h);
                    a.lineTo(1.12f*w,1.2f*h);a.close();}
                silk[i]=i==0?line(.48f*w,.12f*h,.65f*w,.42f*h,0x0044c4ff,0x705ca7ff,0x98f6ffff,0x1939b9fb):
                    i==1?line(0,.68f*h,w,.96f*h,0x7affffff,0x5279e0ff,0x8977a7ff,0xcbf3f5ff):
                    line(.45f*w,.8f*h,.64f*w,1.1f*h,0xc0ffffff,0x8584ddff,0x555481ff);
            }
            return;
        }
        rect.set(b); rect.inset(.7f*d,.7f*d);
        float r=Math.min(radius,Math.min(rect.height(),rect.width())*.5f);
        clipping.reset();clipping.addRoundRect(rect,r,r,Path.Direction.CW);
        int[] c;
        switch(kind){
            case BLUE:c=new int[]{0xe7489bf7,0xf12468de,0xf61550c8,0xee3978ee};break;
            case JADE:c=new int[]{0xe82cc1bb,0xf007897e,0xf5066d70,0xf40caca2};break;
            case RECORD:c=new int[]{0xecff7780,0xf4de304e,0xf2bd163c,0xedfc5060};break;
            case NIGHT:c=new int[]{0xe2668ad2,0xee374e9e,0xf32a397c,0xe85262c4};break;
            case AMBER:c=new int[]{0xeaf0a545,0xf3b65b08,0xf1904600,0xe6c66a12};break;
            case FROST:c=new int[]{0xf5ffffff,0xe3f6fbff,0xd7f0f5ff,0xf1ffffff};break;
            default:c=new int[]{0xc8ffffff,0xa4faffff,0x89f2f7ff,0xb9ffffff};
        }
        base=line(x,y,x+w*.12f,y+h,c);
        rim=line(x,y,x+w*.44f,y+h,0xffffffff,0xcaffffff,0x40ffffff,0xdfffffff);
        highlight=line(x,y,x,y+Math.min(16*d,h*.38f),kind==ICE?0xa9ffffff:0x70ffffff,0x00ffffff);
        shade=line(x,y+h-8*d,x,y+h,0x00bcdfff,0x5367abfa);
    }
    private void brush(Shader s){p.setShader(s);p.setAlpha(alpha);}
    @Override public void draw(Canvas c) {
        if(base==null)return;
        p.setStyle(Paint.Style.FILL);brush(base);
        if(kind==SKY){
            c.drawRect(getBounds(),p);
            for(Shader s:haze){brush(s);c.drawRect(getBounds(),p);}
            for(int i=0;i<3;i++){
                p.setStyle(Paint.Style.FILL);brush(silk[i]);c.drawPath(waves[i],p);
                p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setColor(0x88ffffff);p.setStrokeWidth(1.2f*d);
                c.drawPath(waves[i],p);
            }
            p.setColor(Color.WHITE);
            return;
        }
        c.drawPath(clipping,p);
        brush(highlight);c.drawPath(clipping,p);
        brush(shade);c.drawPath(clipping,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.15f*d);brush(rim);c.drawPath(clipping,p);
    }
    @Override public void getOutline(Outline o){
        if(!rect.isEmpty()){o.setRoundRect(getBounds(),radius);o.setAlpha(.45f);}
    }
    @Override public void setAlpha(int a){alpha=a;invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return kind==SKY && alpha==255?PixelFormat.OPAQUE:PixelFormat.TRANSLUCENT;}
}
