package com.maplecraft;
import org.junit.Test;
import java.util.Set;
import static org.junit.Assert.*;

public class ApplicationAbiTest {
    @Test public void arm64PackageOnX86HostUsesInstalledArm64Isa(){assertEquals("arm64-v8a",ApplicationAbi.select("/data/app/pkg/lib/arm64",Set.of("arm64-v8a"),new String[]{"x86_64","x86","arm64-v8a","armeabi-v7a"}));}
    @Test public void universalPackageStillUsesTheInstalledIsaRatherThanHostPreference(){assertEquals("arm64-v8a",ApplicationAbi.select("/data/app/pkg/lib/arm64",Set.of("x86_64","arm64-v8a"),new String[]{"x86_64","arm64-v8a"}));}
    @Test public void nativeX86AndArmDevicesKeepTheirAbi(){for(String abi:new String[]{"x86_64","x86","arm64-v8a","armeabi-v7a"})assertEquals(abi,ApplicationAbi.select("/data/app/pkg/lib/"+abi,Set.of(abi),new String[]{abi}));}
    @Test public void unknownDirectoryFallsBackToSupportedPackagedIntersection(){assertEquals("arm64-v8a",ApplicationAbi.select("/system/lib64",Set.of("arm64-v8a"),new String[]{"x86_64","arm64-v8a"}));assertNull(ApplicationAbi.select("/system/lib64",Set.of("arm64-v8a"),new String[]{"x86_64"}));}
}
