package de.eaglemobile.viewer;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Compact, measured multi-line layout for the conflict/legacy tag editor. */
final class ChipFlow extends ViewGroup {
    private final int gap;
    ChipFlow(Context context){super(context);gap=Math.round(6*getResources().getDisplayMetrics().density);}
    @Override protected LayoutParams generateDefaultLayoutParams(){return new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT);}
    @Override protected void onMeasure(int ws,int hs){
        int width=MeasureSpec.getSize(ws),x=0,y=0,line=0;
        for(int i=0;i<getChildCount();i++){View v=getChildAt(i);if(v.getVisibility()==GONE)continue;
            v.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.AT_MOST),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            int w=v.getMeasuredWidth(),h=v.getMeasuredHeight();if(x>0&&x+w>width){y+=line+gap;x=0;line=0;}x+=w+gap;line=Math.max(line,h);
        }
        setMeasuredDimension(resolveSize(width,ws),resolveSize(y+line,hs));
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        int width=r-l,x=0,y=0,line=0;
        for(int i=0;i<getChildCount();i++){View v=getChildAt(i);if(v.getVisibility()==GONE)continue;
            int w=v.getMeasuredWidth(),h=v.getMeasuredHeight();if(x>0&&x+w>width){y+=line+gap;x=0;line=0;}v.layout(x,y,x+w,y+h);x+=w+gap;line=Math.max(line,h);
        }
    }
}
