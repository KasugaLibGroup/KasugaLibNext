package cn.kycraft.lattice.test.inject;


import jakarta.inject.Named;
import jakarta.inject.Singleton;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;

@Singleton
@Named("mustNotInject")
@BeanOnlyIn.Never
public class TestMustNotInjectBean implements TestBean {
    static {
        TestFlags.notInjectBeanLoaded = true;
    }
}
