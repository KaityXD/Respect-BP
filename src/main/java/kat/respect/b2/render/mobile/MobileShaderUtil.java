package kat.respect.b2.render.mobile;

import kat.respect.b2.RespectB2Mod;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class MobileShaderUtil {

    private MobileShaderUtil() {}

    public static int createShader(String fragmentResource, String vertexResource) {
        String fragmentSource = getShaderResource(fragmentResource);
        String vertexSource = getShaderResource(vertexResource);

        if (fragmentSource == null || vertexSource == null) {
            System.err.println("[respect-mobile] Failed to find shader sources: " + fragmentResource + " / " + vertexResource);
            return -1;
        }

        int fragmentId = GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER);
        int vertexId = GL20.glCreateShader(GL20.GL_VERTEX_SHADER);

        GL20.glShaderSource(fragmentId, fragmentSource);
        GL20.glShaderSource(vertexId, vertexSource);
        GL20.glCompileShader(fragmentId);
        GL20.glCompileShader(vertexId);

        if (isShaderInvalid(fragmentId, fragmentResource)) {
            GL20.glDeleteShader(fragmentId);
            GL20.glDeleteShader(vertexId);
            return -1;
        }
        if (isShaderInvalid(vertexId, vertexResource)) {
            GL20.glDeleteShader(fragmentId);
            GL20.glDeleteShader(vertexId);
            return -1;
        }

        int programId = GL20.glCreateProgram();
        GL20.glAttachShader(programId, fragmentId);
        GL20.glAttachShader(programId, vertexId);
        GL20.glLinkProgram(programId);

        int linkStatus = GL20.glGetProgrami(programId, GL20.GL_LINK_STATUS);
        if (linkStatus == GL11.GL_FALSE) {
            String log = GL20.glGetProgramInfoLog(programId, 8192);
            System.err.println("[respect-mobile] Program link failed (" + fragmentResource + " + " + vertexResource + "): " + log);
            GL20.glDeleteShader(fragmentId);
            GL20.glDeleteShader(vertexId);
            GL20.glDeleteProgram(programId);
            return -1;
        }

        GL20.glDeleteShader(fragmentId);
        GL20.glDeleteShader(vertexId);
        return programId;
    }

    private static boolean isShaderInvalid(int shaderId, String source) {
        boolean compiled = GL20.glGetShaderi(shaderId, GL20.GL_COMPILE_STATUS) == GL11.GL_TRUE;
        if (compiled) return false;

        String shaderLog = GL20.glGetShaderInfoLog(shaderId, 8192);
        System.err.println("[respect-mobile] Error compiling shader: " + source);
        System.err.println("----------------------------------------");
        System.err.println(shaderLog);
        return true;
    }

    public static InputStream getResourceStream(String path) {
        String clean = path.startsWith("/") ? path.substring(1) : path;
        String slash = "/" + clean;

        InputStream is = MobileShaderUtil.class.getClassLoader().getResourceAsStream(clean);
        if (is != null) return is;

        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        if (cl != null) {
            is = cl.getResourceAsStream(clean);
            if (is != null) return is;
        }

        is = MobileShaderUtil.class.getResourceAsStream(slash);
        if (is != null) return is;

        try {
            is = RespectB2Mod.class.getClassLoader().getResourceAsStream(clean);
            if (is != null) return is;
            return RespectB2Mod.class.getResourceAsStream(slash);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String getShaderResource(String resource) {
        String cleanResource = resource.startsWith("/") ? resource.substring(1) : resource;
        String path = "assets/respect/mobile/shaders/" + cleanResource;
        try (InputStream in = getResourceStream(path)) {
            if (in != null) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            try (InputStream in2 = getResourceStream(cleanResource)) {
                if (in2 != null) {
                    return new String(in2.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
            System.err.println("[respect-mobile] Could not find shader resource: " + resource);
            return null;
        } catch (Exception e) {
            System.err.println("[respect-mobile] Error reading shader " + path + ": " + e.getMessage());
            return null;
        }
    }
}
