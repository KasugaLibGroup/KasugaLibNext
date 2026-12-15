package cn.kycraft.lattice.scripting.discovery;

import java.io.IOException;

public class PackageLoadingError extends RuntimeException{
    public PackageLoadingError(IOException e) {
        super(e);
    }

    public PackageLoadingError(String s) {
        super(s);
    }

    public PackageLoadingError(Throwable cause) {
        super(cause);
    }
}
