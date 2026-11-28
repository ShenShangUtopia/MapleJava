package com.maplecraft;

import java.io.File;
import java.util.*;

/** Installed native-library ISA takes precedence over the host CPU when a native bridge is used. */
public final class ApplicationAbi {
    private ApplicationAbi(){}
    public static String select(String nativeLibraryDir,Set<String> packaged,String[] supported) {
        String isa=nativeLibraryDir==null?"":new File(nativeLibraryDir).getName();
        String installed=switch(isa){case "arm64","arm64-v8a"->"arm64-v8a";case "arm","armeabi-v7a"->"armeabi-v7a";case "x86_64"->"x86_64";case "x86"->"x86";default->null;};
        if(installed!=null&&packaged.contains(installed))return installed;
        for(String abi:supported)if(packaged.contains(abi))return abi;
        return null;
    }
}
