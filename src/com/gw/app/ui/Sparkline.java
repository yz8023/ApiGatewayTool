package com.gw.app.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import com.gw.app.Fmt;
import com.gw.app.Model;

import java.util.List;

/**
 * 余额走势图（自绘，不依赖任何图表库）。
 *
 * - 折线 + 渐变面积 + 末点圆点
 * - 三个刻度（最大值 / 中值 / 最小值）与时间跨度
 * - 数据不足 2 个点时显示「再同步几次就有走势」
 */
public class Sparkline extends View {

    private List<Model.BalancePoint> points;
    private double min = 0, max = 1;
    private final Paint pLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pGrid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path fill = new Path();
    private String emptyText = "再同步几次就会出现余额走势";

    public Sparkline(Context c) {
        super(c);
        pLine.setStyle(Paint.Style.STROKE);
        pLine.setStrokeWidth(U.dp(c, 2));
        pLine.setStrokeCap(Paint.Cap.ROUND);
        pLine.setStrokeJoin(Paint.Join.ROUND);
        pLine.setColor(U.PRIMARY);
        pFill.setStyle(Paint.Style.FILL);
        pGrid.setStyle(Paint.Style.STROKE);
        pGrid.setStrokeWidth(U.dp(c, 1));
        pGrid.setColor(0x1F2C333D);
        pText.setColor(U.TEXT3);
        pText.setTextSize(U.dp(c, 9.5f));
        pDot.setStyle(Paint.Style.FILL);
        pDot.setColor(U.PRIMARY);
    }

    public static Sparkline of(Activity a, List<Model.BalancePoint> pts, float heightDp) {
        Sparkline s = new Sparkline(a);
        s.setPoints(pts);
        s.setLayoutParams(new android.widget.LinearLayout.LayoutParams(-1, U.dp(a, (int) heightDp)));
        return s;
    }

    public Sparkline emptyText(String t) {
        emptyText = t;
        invalidate();
        return this;
    }

    public void setPoints(List<Model.BalancePoint> pts) {
        points = pts;
        min = Double.MAX_VALUE;
        max = -Double.MAX_VALUE;
        if (pts != null) {
            for (Model.BalancePoint b : pts) {
                if (b.balance < 0) continue;
                min = Math.min(min, b.balance);
                max = Math.max(max, b.balance);
            }
        }
        if (min == Double.MAX_VALUE) { min = 0; max = 1; }
        if (Math.abs(max - min) < 1e-9) { min = Math.max(0, min - 1); max = max + 1; }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float padL = U.dp(getContext(), 2), padR = U.dp(getContext(), 40);
        float padT = U.dp(getContext(), 12), padB = U.dp(getContext(), 14);
        float plotW = Math.max(1, w - padL - padR);
        float plotH = Math.max(1, h - padT - padB);

        // 横向网格 3 条
        for (int i = 0; i <= 2; i++) {
            float y = padT + plotH * i / 2f;
            c.drawLine(padL, y, padL + plotW, y, pGrid);
        }

        int n = 0;
        if (points != null) for (Model.BalancePoint b : points) if (b.balance >= 0) n++;

        if (n < 2) {
            c.drawText(emptyText, padL + U.dp(getContext(), 4),
                    padT + plotH / 2f + U.dp(getContext(), 3), pText);
            drawScale(c, padT, plotH, padL + plotW);
            return;
        }

        path.reset();
        fill.reset();
        long t0 = points.get(0).at, t1 = points.get(points.size() - 1).at;
        if (t1 <= t0) t1 = t0 + 1;
        boolean started = false;
        float lastX = padL, lastY = padT + plotH;
        for (Model.BalancePoint b : points) {
            if (b.balance < 0) continue;
            float x = padL + plotW * (b.at - t0) / (float) (t1 - t0);
            float y = padT + plotH * (1f - (float) ((b.balance - min) / (max - min)));
            if (!started) {
                path.moveTo(x, y);
                fill.moveTo(x, padT + plotH);
                fill.lineTo(x, y);
                started = true;
            } else {
                path.lineTo(x, y);
                fill.lineTo(x, y);
            }
            lastX = x;
            lastY = y;
        }
        fill.lineTo(lastX, padT + plotH);
        fill.close();

        pFill.setShader(new LinearGradient(0, padT, 0, padT + plotH,
                0x559FC2FF, 0x009FC2FF, Shader.TileMode.CLAMP));
        c.drawPath(fill, pFill);
        pFill.setShader(null);
        c.drawPath(path, pLine);
        c.drawCircle(lastX, lastY, U.dp(getContext(), 3), pDot);

        drawScale(c, padT, plotH, padL + plotW);
    }

    /** 右侧刻度：最大值 / 中值 / 最小值 */
    private void drawScale(Canvas c, float padT, float plotH, float x) {
        String[] labels = {
                Fmt.money(max), Fmt.money((max + min) / 2), Fmt.money(min)
        };
        for (int i = 0; i <= 2; i++) {
            float y = padT + plotH * i / 2f + U.dp(getContext(), 3);
            c.drawText(labels[i], x + U.dp(getContext(), 6), y, pText);
        }
    }
}
