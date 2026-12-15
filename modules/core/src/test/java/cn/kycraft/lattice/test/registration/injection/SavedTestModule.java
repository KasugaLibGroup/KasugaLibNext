package cn.kycraft.lattice.test.registration.injection;

import io.micronaut.context.annotation.Context;
import jakarta.inject.Inject;
import cn.kycraft.lattice.inject.auto_configure.Saved;

@Context
public class SavedTestModule {

    @Inject()
    Saved<MySavedData> myData;

    public Saved<MySavedData> getMyData() {
        return myData;
    }
}
