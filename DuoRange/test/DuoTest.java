package local.menglong.duorange;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Binder;
import android.os.Bundle;
import android.os.Parcel;
import java.util.Arrays;

/** Android runtime checks using a local fake service and an off-screen bitmap. */
public final class DuoTest {
    private static final String PACKAGE = "local.menglong.duorange";
    private static int checks;

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    private static final class FakeCar extends Binder {
        int calls;
        boolean truncated;

        @Override protected boolean onTransact(int code, Parcel request, Parcel reply, int flags) {
            calls++;
            check(flags == 0 && reply != null, "expected synchronous read");
            request.enforceInterface("com.gwm.android.adapter.IGwmAdapterService");
            check(request.readInt() == 1 && PACKAGE.equals(request.readString()), "caller");
            String[] keys = request.createStringArray();
            check(request.createStringArray().length == 0, "empty modifiers");
            check(request.readInt() == 1, "read mode");
            Bundle extras = request.readBundle();
            check(request.dataAvail() == 0, "trailing request bytes");
            reply.writeNoException();
            if (code == 1) {
                check(Arrays.equals(keys, Engine.IDS), "requested frame");
                check(extras == null, "batch extras");
                String[] values = {"88", null, "60", "24.8", "0.0", "99043",
                        "0", "0", "0", "3", "0", "3"};
                reply.writeStringArray(truncated ? new String[]{"88"} : values);
            } else if (code == 6) {
                check(Arrays.equals(keys, new String[]{Engine.IDS[0]}), "requested SOC");
                check(extras != null && extras.isEmpty(), "single extras");
                Bundle result = new Bundle();
                result.putInt("value", 88);
                reply.writeInt(1);
                reply.writeBundle(result);
            } else {
                throw new AssertionError("unexpected transaction " + code);
            }
            return true;
        }
    }

    private static Engine.Pair fakeRead() throws Exception {
        FakeCar remote = new FakeCar();
        String[] values = CarRead.read(remote, PACKAGE);
        Engine.Frame frame = new Engine.Frame(values, 1000);
        check(frame.soc == 88 && frame.tank == 60 && frame.ev == 24.8, "decoded frame");
        Engine engine = new Engine();
        Engine.Params params = new Engine.Params();
        engine.accept(frame, params);
        check(engine.calc(frame, params, 1000).g.isEmpty(), "no inferred fuel rate");
        params.userG = 8.5;
        Engine.Pair pair = engine.calc(frame, params, 1000);
        check("84".equals(pair.e) && "388".equals(pair.g) && "33.0 L".equals(pair.liters), "dynamic values");
        check("88".equals(CarRead.single(remote, PACKAGE, Engine.IDS[0])), "single SOC");
        remote.truncated = true;
        check(CarRead.read(remote, PACKAGE) == null, "discard incomplete frame");
        check(remote.calls == 3, "unexpected service calls");
        System.out.println("Local Binder PASS: e=" + pair.e + " g=" + pair.g);
        return pair;
    }

    private static void positions() {
        Positions original = new Positions();
        Positions p = new Positions(original);
        check(!p.collide(), "initial layout");
        p.set(0, -2, -2, -1);
        check(p.s[0] == Positions.MIN, "minimum scale");
        check(Math.abs(p.x[0] * p.w - p.halfW(0)) < .01f, "left clamp");
        check(Math.abs(p.y[0] * p.h - p.halfH(0)) < .01f, "top clamp");
        p.set(0, 2, 2, 2);
        check(p.s[0] == Positions.MAX, "maximum scale");
        check(Math.abs((1 - p.x[0]) * p.w - p.halfW(0)) < .01f, "right clamp");
        check(Math.abs((1 - p.y[0]) * p.h - p.halfH(0)) < .01f, "bottom clamp");
        p.set(0, .5f, .5f, .05f);
        p.set(1, .65f, .5f, .05f);
        check(!p.collide(), "small separated digits");
        p.set(0, .5f, .5f, .18f);
        p.set(1, .65f, .5f, .18f);
        check(p.collide(), "scale creates overlap");
        p.set(1, .5f, .8f, .18f);
        check(!p.collide(), "vertical separation");
        p.set(1, .5f, .5f, .04f);
        check(p.collide(), "drag onto another digit");
        check(!original.collide() && original.x[0] != p.x[0], "copy independence");
        p = new Positions(original);
        p.set(2,p.x[1],p.y[1],p.s[1]);
        check(p.collide() && !p.safe(), "third collision");
        p.volume=false;
        check(p.safe(), "hidden third digit excluded from collision detection");
        check(p.placeVolume() && p.safe() && p.x[1]==original.x[1] && p.y[1]==original.y[1],"position new digit around fuel");
        p.w = 480;
        p.h = 1280;
        p.set(0, 1, 1, .18f);
        check(p.s[0] < Positions.MAX && p.x[0] * p.w >= p.halfW(0), "narrow screen");
        System.out.println("Position clamp, scaling and collision PASS");
    }

    private static void render(Engine.Pair values) {
        Positions p = new Positions();
        Bitmap image = Bitmap.createBitmap(p.w, p.h, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(image);
            Paint paint = new Paint();
            for (int i = 0; i < Positions.BASE; i++) {
                Projector.paintDigit(canvas, paint, values.value(i), i,
                        p.x[i] * p.w, p.y[i] * p.h, p.s[i] * p.h);
            }
            int[] row = new int[p.w];
            int[] ink = new int[Positions.BASE], solid = new int[Positions.BASE];
            for (int y = 0; y < p.h; y++) {
                image.getPixels(row, 0, p.w, 0, y, p.w, 1);
                for (int x = 0; x < p.w; x++) {
                    int color = row[x];
                    if (Color.alpha(color) == 0) continue;
                    int i = x >= p.w / 2 ? 0 : y < p.top(2) ? 1 : 2;
                    if (Math.abs(x + .5f - p.x[i] * p.w) > p.halfW(i) + 1 ||
                            Math.abs(y + .5f - p.y[i] * p.h) > p.halfH(i) + 1) {
                        throw new AssertionError("paint outside digit boxes at " + x + "," + y);
                    }
                    ink[i]++;
                    if (color == (i == 0 ? Projector.ELECTRIC : Projector.FUEL)) solid[i]++;
                }
            }
            check(Projector.ELECTRIC != Projector.FUEL, "two different colors");
            for (int i = 0; i < Positions.BASE; i++) {
                check(solid[i] > 0, "expected digit color " + i);
                check(ink[i] < 4 * p.halfW(i) * p.halfH(i), "no filled background " + i);
            }
            System.out.println("Canvas PASS: colored pixels " + Arrays.toString(solid)
                    + ", transparent outside digits");
        } finally {
            image.recycle();
        }
    }

    public static void main(String[] args) throws Exception {
        for (String name : new String[]{"MainActivity", "RangeService", "Editor", "Projector"}) {
            Class<?> type = Class.forName(PACKAGE + "." + name, false, DuoTest.class.getClassLoader());
            check(type.getDeclaredMethods().length > 0, "resolution of " + name);
        }
        System.out.println("Component class resolution PASS");
        EngineTest.main(args);
        positions();
        Engine.Pair values = fakeRead();
        render(values);
        System.out.println("DuoTest PASS (" + checks + " checks)");
    }
}
