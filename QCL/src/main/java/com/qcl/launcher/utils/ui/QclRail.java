package com.qcl.launcher.utils.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/** Fixed order, two columns on short displays, no scrolling or hidden entries. */
public final class QclRail extends ViewGroup {
    private int columns, rows;
    public QclRail(Context context, AttributeSet attrs) { super(context, attrs); }
    private int px(int dp) { return Math.round(dp * getResources().getDisplayMetrics().density); }
    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        for (int i=0; i<getChildCount(); i++) {
            View item=getChildAt(i);
            item.setTooltipText(item.getContentDescription());
        }
    }
    @Override protected void onMeasure(int w, int h) {
        int height=MeasureSpec.getSize(h);
        columns=PhoneLayout.columns(Math.round(height/getResources().getDisplayMetrics().density), getChildCount());
        rows=Math.max(1,(getChildCount()+columns-1)/columns);
        int width=resolveSize(px(PhoneLayout.railWidth(columns)),w);
        setMeasuredDimension(width,height);
        int cellW=Math.max(0,(width-2*px(4))/columns);
        int cellH=Math.max(0,(height-2*px(4))/rows);
        for (int i=0; i<getChildCount(); i++)
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cellW,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(cellH,MeasureSpec.EXACTLY));
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
        for (int i=0; i<getChildCount(); i++) {
            View v=getChildAt(i);
            int col=i%columns;
            if (getLayoutDirection()==LAYOUT_DIRECTION_RTL) col=columns-1-col;
            int x=px(4)+col*v.getMeasuredWidth(), y=px(4)+(i/columns)*v.getMeasuredHeight();
            v.layout(x,y,x+v.getMeasuredWidth(),y+v.getMeasuredHeight());
        }
    }
}
