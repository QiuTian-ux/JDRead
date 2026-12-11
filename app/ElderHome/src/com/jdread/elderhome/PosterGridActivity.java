package com.jdread.elderhome;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * P63：休眠海报【网格选择器】（用户定案："界面等比例缩小每一页可以看四个息屏图片，
 * 如果最多支持 8 个即两页按确认选择"）。
 *
 * 墨水屏 UI（硬约定 1）：白底黑字、2×2 缩略网格（等比缩小）、粗黑焦点框、无系统标题栏。
 * 五键：左右/上下 = 在 2×2 格间移动（跨页自动翻）；确定 = 固定该张并立即应用；
 *       第 0 页首行按上 = 返回设置页（铁律出口）。
 * 上限：8 张（Web UI 同步拒收第 9 张）。缩略为灰度轻量版（FS 抖动在应用时才做）。
 */
public final class PosterGridActivity extends Activity implements KeyRouter.Host {

    private static final int COLS = 2;
    private static final int ROWS = 2;
    private static final int PER_PAGE = COLS * ROWS;
    private static final int MAX_POSTERS = 8;

    private List<String> names = new ArrayList<String>();
    private int page = 0;          // 页索引（0..）
    private int cell = 0;          // 页内格索引 0..3
    private Grid grid;

    /** 自绘网格视图 */
    private final class Grid extends View {
        private final Paint fill = new Paint();
        private final Paint frame = new Paint();
        private final Paint text = new Paint();
        private final Paint dim = new Paint();
        private final Paint dimBg = new Paint();
        private Bitmap[] thumbs = new Bitmap[PER_PAGE];
        private int tw = -1, th = -1;

        Grid(Context c) {
            super(c);
            fill.setStyle(Paint.Style.FILL);
            frame.setStyle(Paint.Style.STROKE);
            frame.setColor(0xFF000000);
            text.setColor(0xFF000000);
            text.setTextSize(26f);
            text.setAntiAlias(false);
            dim.setColor(0xFF999999);
            dim.setTextSize(24f);
            dim.setAntiAlias(false);
            dimBg.setColor(0xFFEEEEEE);
        }

        private void releaseThumbs() {
            for (int i = 0; i < thumbs.length; i++) {
                if (thumbs[i] != null) {
                    thumbs[i].recycle();
                    thumbs[i] = null;
                }
            }
        }

        /** 缩略：灰度 + cover 到格子尺寸（轻量，无 FS 抖动——应用时才做全量处理） */
        private Bitmap thumb(String name, int w, int h) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(new File(Posters.DIR, name).getAbsolutePath(), o);
                int sample = 1;
                while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) {
                    sample *= 2;
                }
                BitmapFactory.Options o2 = new BitmapFactory.Options();
                o2.inSampleSize = sample;
                o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap src = BitmapFactory.decodeFile(new File(Posters.DIR, name).getAbsolutePath(), o2);
                if (src == null) {
                    return null;
                }
                // P63：缩略显示【原方向】缩小版（旋转只在应用管线里做）——预览=这张图本身
                return Posters.fitPub(Posters.toGrayscalePub(src), w, h);
            } catch (Throwable t) {
                return null;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int vw = getWidth();
            int vh = getHeight();
            canvas.drawColor(0xFFFFFFFF);
            if (tw != vw || th != vh) {
                releaseThumbs();
                tw = vw;
                th = vh;
            }
            canvas.drawText("休眠海报  " + (globalIndex() + 1) + "/" + names.size()
                    + "  共 " + Math.max(1, (names.size() + PER_PAGE - 1) / PER_PAGE) + " 页",
                    20f, 40f, text);
            frame.setStrokeWidth(2f);
            canvas.drawLine(0, 54f, vw, 54f, frame);
            int gap = 20;
            int top = 74;
            int gridH = vh - top - 84;
            int cellW = (vw - gap * (COLS + 1)) / COLS;
            int cellH = (gridH - gap * (ROWS + 1)) / ROWS;
            for (int c = 0; c < COLS; c++) {
                for (int r = 0; r < ROWS; r++) {
                    int ci = r * COLS + c;
                    int gx = gap + c * (cellW + gap);
                    int gy = top + gap + r * (cellH + gap);
                    int gi = page * PER_PAGE + ci;
                    boolean has = gi < names.size();
                    boolean focus = ci == cell;
                    if (has && thumbs[ci] == null) {
                        thumbs[ci] = thumb(names.get(gi), cellW - 8, cellH - 8);
                    }
                    if (has && thumbs[ci] != null) {
                        canvas.drawBitmap(thumbs[ci], gx + 4, gy + 4, fill);
                    } else {
                        canvas.drawRect(gx, gy, gx + cellW, gy + cellH, dimBg);
                        canvas.drawText("空位", gx + cellW / 2 - 30, gy + cellH / 2, dim);
                    }
                    if (focus) {
                        frame.setStrokeWidth(6f);
                        canvas.drawRect(gx - 4, gy - 4, gx + cellW + 4, gy + cellH + 4, frame);
                    } else {
                        frame.setStrokeWidth(1f);
                        canvas.drawRect(gx, gy, gx + cellW, gy + cellH, frame);
                    }
                }
            }
            dim.setColor(0xFF666666);
            canvas.drawText("方向键=选择 · 确定=固定并应用 · 首行按上=退出", 20f, vh - 26f, dim);
            dim.setColor(0xFF999999);
        }

        void resetCache() {
            releaseThumbs();
            invalidate();
        }

        /** P75：鼠标点格子 = 选中该格 + 立即应用（等价「确定」）；空位不响应 */
        @Override
        public boolean onTouchEvent(android.view.MotionEvent ev) {
            if (ev.getActionMasked() != android.view.MotionEvent.ACTION_UP) {
                return true;
            }
            int gap = 20;
            int top = 74;
            int gridH = getHeight() - top - 84;
            int cellW = (getWidth() - gap * (COLS + 1)) / COLS;
            int cellH = (gridH - gap * (ROWS + 1)) / ROWS;
            if (cellW <= 0 || cellH <= 0) {
                return true;
            }
            int c = (int) Math.floor((ev.getX() - gap) / (double) (cellW + gap));
            int r = (int) Math.floor((ev.getY() - top - gap) / (double) (cellH + gap));
            if (c < 0 || c >= COLS || r < 0 || r >= ROWS) {
                return true;
            }
            int ci = r * COLS + c;
            if (page * PER_PAGE + ci >= names.size()) {
                return true;
            }
            if (ci != cell) {
                cell = ci;
                invalidate();          // 先让黑框落到被点的格
            }
            applyCurrent();            // 再应用（等价「确定」）
            return true;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);   // 去掉系统标题栏（安卓图标+JDRead OS）
        reload();
        grid = new Grid(this);
        setContentView(grid);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }

    private void reload() {
        List<String> all = Posters.list();
        names = new ArrayList<String>();
        for (int i = 0; i < all.size() && i < MAX_POSTERS; i++) {
            names.add(all.get(i));
        }
        int pageCnt = Math.max(1, (names.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(0, Math.min(page, pageCnt - 1));
        int pageRows = Math.max(1, Math.min(ROWS, (names.size() - page * PER_PAGE + COLS - 1) / COLS));
        cell = Math.max(0, Math.min(cell, pageRows * COLS - 1));
        if (grid != null) {
            grid.resetCache();
        }
    }

    private int globalIndex() {
        return page * PER_PAGE + cell;
    }

    /** 移动：dx/dy 格步进；越界翻页；第 0 页首行上移 = 返回（铁律出口） */
    private void move(int dx, int dy) {
        int total = names.size();
        int c = cell % COLS;
        int r = cell / COLS;
        int nc = Math.max(0, Math.min(COLS - 1, c + dx));
        int nr = r + dy;
        int pageCnt = Math.max(1, (total + PER_PAGE - 1) / PER_PAGE);
        if (nr < 0) {
            if (page > 0) {
                page--;
                cell = (ROWS - 1) * COLS + nc;
                reload();
            } else {
                finish();      // 铁律出口：第 0 页首行按上 = 返回设置页
            }
            return;
        }
        if (nr >= ROWS) {
            if (page + 1 < pageCnt) {
                page++;
                cell = nc;
                reload();
            }
            return;
        }
        int newCell = nr * COLS + nc;
        int ni = page * PER_PAGE + newCell;
        if (ni >= total) {
            return;             // 空格不可聚焦
        }
        cell = newCell;
        reload();
    }

    /** 确定键：固定该张 + 立即应用 */
    private void applyCurrent() {
        int gi = globalIndex();
        if (gi >= names.size()) {
            return;
        }
        String name = names.get(gi);
        AppSettings.put("poster_mode", "fixed");
        AppSettings.put("poster_fixed", name);
        String r = Posters.apply("fixed", name);
        toast(r.replace("\n", " ｜ "));
    }

    private void toast(String m) {
        android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // P61：输入统一走 KeyRouter.Input 层（WASD 与方向键等价）
        return KeyRouter.dispatch(this, keyCode) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onAction(int action) {
        switch (action) {
            case KeyRouter.LEFT:
                move(-1, 0);
                return true;
            case KeyRouter.RIGHT:
                move(1, 0);
                return true;
            case KeyRouter.UP:
                move(0, -1);
                return true;
            case KeyRouter.DOWN:
                move(0, 1);
                return true;
            case KeyRouter.OK:
                applyCurrent();
                return true;
            default:
                return false;
        }
    }
}
