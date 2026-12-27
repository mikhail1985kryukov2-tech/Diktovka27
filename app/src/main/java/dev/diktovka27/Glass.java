package dev.diktovka27;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Translucent optical surfaces. Gradients are cached between layout changes. */
final class Glass extends Drawable {
    static final int SKY=0, ICE=1, BLUE=2, JADE=3, RECORD=4, NIGHT=5, AMBER=6, FROST=7;
    private static final Shader.TileMode CLAMP=Shader.TileMode.CLAMP;
    private final int kind;
    private final boolean dark;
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
        this(kind,density,corner,false);
    }
    Glass(int kind,float density,int corner,boolean dark){
        this.kind=kind;d=density;radius=corner*d;this.dark=dark;
    }
    private Shader line(float x,float y,float a,float b,int... colors){
        return new LinearGradient(x,y,a,b,colors,null,CLAMP);
    }
    @Override protected void onBoundsChange(Rect b) {
        float x=b.left,y=b.top,w=b.width(),h=b.height();
        if(w<=0||h<=0)return;
        if(kind==SKY){
            base=line(0,0,w,h,dark?0xff101820:0xfff6f8fa,dark?0xff172832:0xffedf7f5);
            haze[0]=new RadialGradient(w*.08f,h*.18f,.9f*w,dark?0x3043baa8:0x307bd8c5,0x0038b7a4,CLAMP);
            haze[1]=new RadialGradient(w*.96f,h*.72f,.8f*w,dark?0x292d617a:0x256995c9,0x002d617a,CLAMP);
            haze[2]=new RadialGradient(w*.25f,h*.93f,.66f*w,dark?0x1d63c3ad:0x24abeccb,0x0063c3ad,CLAMP);
            return;
        }
        rect.set(b); rect.inset(.7f*d,.7f*d);
        float r=Math.min(radius,Math.min(rect.height(),rect.width())*.5f);
        clipping.reset();clipping.addRoundRect(rect,r,r,Path.Direction.CW);
        int[] c;
        switch(kind){
            case BLUE:c=new int[]{0xff14766b,0xff08675e,0xff095953,0xff106c61};break;
            case JADE:c=new int[]{0xff168276,0xff08786a,0xff0a645d,0xff168276};break;
            case RECORD:c=new int[]{0xecff7780,0xf4de304e,0xf2bd163c,0xedfc5060};break;
            case NIGHT:c=new int[]{0xe2668ad2,0xee374e9e,0xf32a397c,0xe85262c4};break;
            case AMBER:c=new int[]{0xeaf0a545,0xf3b65b08,0xf1904600,0xe6c66a12};break;
            case FROST:c=dark?new int[]{0xff22313a,0xff1a2832}:new int[]{0xfffbfdfd,0xffedf4f3};break;
            default:c=dark?new int[]{0xff253743,0xff1c2a34}:new int[]{0xfffdfefe,0xfff1f7f6};
        }
        base=line(x,y,x+w*.12f,y+h,c);
        rim=line(x,y,x+w*.44f,y+h,dark?0x405e8992:0xbfffffff,dark?0x204a7380:0x38678986,dark?0x2a88b4b8:0x40ffffff);
        highlight=line(x,y,x,y+Math.min(16*d,h*.38f),dark?0x09ffffff:kind==ICE?0x38ffffff:0x0affffff,0x00ffffff);
        shade=line(x,y+h-8*d,x,y+h,0x00bcdfff,dark?0x08101010:0x086caaa3);
    }
    private void brush(Shader s){p.setShader(s);p.setAlpha(alpha);}
    @Override public void draw(Canvas c) {
        if(base==null)return;
        p.setStyle(Paint.Style.FILL);brush(base);
        if(kind==SKY){
            c.drawRect(getBounds(),p);
            for(Shader s:haze){brush(s);c.drawRect(getBounds(),p);}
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
