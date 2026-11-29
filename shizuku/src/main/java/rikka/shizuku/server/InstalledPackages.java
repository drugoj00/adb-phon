package rikka.shizuku.server;

import android.content.pm.PackageInfo;
import android.os.IBinder;
import android.os.ServiceManager;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import rikka.hidden.compat.PackageManagerApis;
import rikka.shizuku.server.util.Logger;

/**
 * Список установленных программ. На Android 17 (API 37) IPackageManager.getInstalledPackages возвращает PackageInfoList вместо
 * ParceledListSlice, и вызов из rikka.hidden:compat 4.4.0 отдаёт пустой список. Тогда не работают список выданных доступов,
 * перенос уже выданных разрешений и рассылка связи программам при запуске сервера. Запасной путь через отражение не зависит от
 * имени возвращаемого класса: нужен только его метод getList().
 */
final class InstalledPackages {
    private static final Logger LOGGER = new Logger("InstalledPackages");

    private InstalledPackages() {
    }

    static List<PackageInfo> get(long flags, int userId) {
        List<PackageInfo> list = null;
        try {
            list = PackageManagerApis.getInstalledPackagesNoThrow(flags, userId);
        } catch (Throwable tr) {
            LOGGER.w(tr, "getInstalledPackages (compat)");
        }
        if (list != null && !list.isEmpty()) return list;
        try {
            return reflect(flags, userId);
        } catch (Throwable tr) {
            LOGGER.e(tr, "getInstalledPackages (reflection)");
            return new ArrayList<>();
        }
    }

    @SuppressWarnings("unchecked")
    private static List<PackageInfo> reflect(long flags, int userId) throws Exception {
        IBinder binder = ServiceManager.getService("package");
        Object pm = Class.forName("android.content.pm.IPackageManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
        for (Method m : pm.getClass().getMethods()) {
            if (!m.getName().equals("getInstalledPackages")) continue;
            Class<?>[] t = m.getParameterTypes();
            if (t.length != 2 || t[1] != int.class) continue;
            Object slice;
            if (t[0] == long.class) slice = m.invoke(pm, flags, userId);
            else if (t[0] == int.class) slice = m.invoke(pm, (int) flags, userId);
            else continue;
            if (slice == null) return new ArrayList<>();
            List<PackageInfo> result = (List<PackageInfo>) slice.getClass().getMethod("getList").invoke(slice);
            LOGGER.i("installed packages by reflection: %d (user %d)", result.size(), userId);
            return result;
        }
        throw new NoSuchMethodException("IPackageManager.getInstalledPackages");
    }
}
