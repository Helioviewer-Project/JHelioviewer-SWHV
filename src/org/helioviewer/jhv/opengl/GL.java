package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

import org.lwjgl.opengles.GLES30;
import org.lwjgl.system.MemoryStack;

// Application-facing OpenGL ES 3.0 API, keeping LWJGL calls in one place.
public final class GL {
    public static String renderer = "";
    static String shadingLanguageVersion = "";
    static String vendor = "";
    public static String version = "";
    static int maxTextureSize;
    static int maxRenderbufferSize;

    static final int ARRAY_BUFFER = GLES30.GL_ARRAY_BUFFER;
    static final int BACK = GLES30.GL_BACK;
    public static final int BLEND = GLES30.GL_BLEND;
    public static final int CLAMP_TO_EDGE = GLES30.GL_CLAMP_TO_EDGE;
    static final int COLOR_ATTACHMENT0 = GLES30.GL_COLOR_ATTACHMENT0;
    static final int COLOR_BUFFER_BIT = GLES30.GL_COLOR_BUFFER_BIT;
    static final int COMPILE_STATUS = GLES30.GL_COMPILE_STATUS;
    public static final int CONTEXT_LOST = 0x0507; // GL_KHR_robustness
    public static final int CULL_FACE = GLES30.GL_CULL_FACE;
    static final int DEPTH_ATTACHMENT = GLES30.GL_DEPTH_ATTACHMENT;
    static final int DEPTH_BUFFER_BIT = GLES30.GL_DEPTH_BUFFER_BIT;
    static final int DEPTH_COMPONENT16 = GLES30.GL_DEPTH_COMPONENT16;
    static final int DEPTH_COMPONENT24 = GLES30.GL_DEPTH_COMPONENT24;
    static final int DEPTH_COMPONENT32F = GLES30.GL_DEPTH_COMPONENT32F;
    public static final int DEPTH_TEST = GLES30.GL_DEPTH_TEST;
    static final int DRAW_FRAMEBUFFER = GLES30.GL_DRAW_FRAMEBUFFER;
    static final int DYNAMIC_DRAW = GLES30.GL_DYNAMIC_DRAW;
    static final int ELEMENT_ARRAY_BUFFER = GLES30.GL_ELEMENT_ARRAY_BUFFER;
    static final int FLOAT = GLES30.GL_FLOAT;
    static final int FRAGMENT_SHADER = GLES30.GL_FRAGMENT_SHADER;
    static final int FRAMEBUFFER = GLES30.GL_FRAMEBUFFER;
    static final int FRAMEBUFFER_COMPLETE = GLES30.GL_FRAMEBUFFER_COMPLETE;
    static final int FUNC_ADD = GLES30.GL_FUNC_ADD;
    static final int HALF_FLOAT = GLES30.GL_HALF_FLOAT;
    static final int INFO_LOG_LENGTH = GLES30.GL_INFO_LOG_LENGTH;
    static final int INVALID_ENUM = GLES30.GL_INVALID_ENUM;
    static final int INVALID_FRAMEBUFFER_OPERATION = GLES30.GL_INVALID_FRAMEBUFFER_OPERATION;
    static final int INVALID_OPERATION = GLES30.GL_INVALID_OPERATION;
    static final int INVALID_VALUE = GLES30.GL_INVALID_VALUE;
    static final int LEQUAL = GLES30.GL_LEQUAL;
    public static final int LINEAR = GLES30.GL_LINEAR;
    public static final int LINEAR_MIPMAP_LINEAR = GLES30.GL_LINEAR_MIPMAP_LINEAR;
    public static final int LINEAR_MIPMAP_NEAREST = GLES30.GL_LINEAR_MIPMAP_NEAREST;
    static final int LINK_STATUS = GLES30.GL_LINK_STATUS;
    static final int MAP_READ_BIT = GLES30.GL_MAP_READ_BIT;
    static final int MAX_RENDERBUFFER_SIZE = GLES30.GL_MAX_RENDERBUFFER_SIZE;
    static final int FRAMEBUFFER_BINDING = GLES30.GL_FRAMEBUFFER_BINDING;
    static final int MAX_SAMPLES = GLES30.GL_MAX_SAMPLES;
    static final int MAX_TEXTURE_SIZE = GLES30.GL_MAX_TEXTURE_SIZE;
    static final int MIRRORED_REPEAT = GLES30.GL_MIRRORED_REPEAT;
    public static final int NEAREST = GLES30.GL_NEAREST;
    public static final int NEAREST_MIPMAP_LINEAR = GLES30.GL_NEAREST_MIPMAP_LINEAR;
    public static final int NEAREST_MIPMAP_NEAREST = GLES30.GL_NEAREST_MIPMAP_NEAREST;
    public static final int NO_ERROR = GLES30.GL_NO_ERROR;
    static final int ONE = GLES30.GL_ONE;
    static final int ONE_MINUS_SRC_ALPHA = GLES30.GL_ONE_MINUS_SRC_ALPHA;
    static final int OUT_OF_MEMORY = GLES30.GL_OUT_OF_MEMORY;
    static final int PIXEL_PACK_BUFFER = GLES30.GL_PIXEL_PACK_BUFFER;
    static final int PIXEL_UNPACK_BUFFER = GLES30.GL_PIXEL_UNPACK_BUFFER;
    static final int POINTS = GLES30.GL_POINTS;
    static final int R32F = GLES30.GL_R32F;
    static final int R8 = GLES30.GL_R8;
    static final int R16F = GLES30.GL_R16F;
    public static final int READ_FRAMEBUFFER = GLES30.GL_READ_FRAMEBUFFER;
    static final int RED = GLES30.GL_RED;
    static final int RENDERER = GLES30.GL_RENDERER;
    static final int RENDERBUFFER = GLES30.GL_RENDERBUFFER;
    static final int REPEAT = GLES30.GL_REPEAT;
    static final int RGB = GLES30.GL_RGB;
    static final int RGB8 = GLES30.GL_RGB8;
    public static final int RGBA = GLES30.GL_RGBA;
    static final int RGBA8 = GLES30.GL_RGBA8;
    public static final int SCISSOR_TEST = GLES30.GL_SCISSOR_TEST;
    static final int SHADING_LANGUAGE_VERSION = GLES30.GL_SHADING_LANGUAGE_VERSION;
    static final int STATIC_DRAW = GLES30.GL_STATIC_DRAW;
    static final int STREAM_DRAW = GLES30.GL_STREAM_DRAW;
    static final int STREAM_READ = GLES30.GL_STREAM_READ;
    static final int TEXTURE0 = GLES30.GL_TEXTURE0;
    public static final int TEXTURE_2D = GLES30.GL_TEXTURE_2D;
    static final int TEXTURE_BASE_LEVEL = GLES30.GL_TEXTURE_BASE_LEVEL;
    static final int TEXTURE_MAG_FILTER = GLES30.GL_TEXTURE_MAG_FILTER;
    static final int TEXTURE_MAX_LEVEL = GLES30.GL_TEXTURE_MAX_LEVEL;
    static final int TEXTURE_MIN_FILTER = GLES30.GL_TEXTURE_MIN_FILTER;
    static final int TEXTURE_WRAP_S = GLES30.GL_TEXTURE_WRAP_S;
    static final int TEXTURE_WRAP_T = GLES30.GL_TEXTURE_WRAP_T;
    public static final int TRIANGLES = GLES30.GL_TRIANGLES;
    public static final int TRIANGLE_STRIP = GLES30.GL_TRIANGLE_STRIP;
    static final int UNIFORM_BLOCK_DATA_SIZE = GLES30.GL_UNIFORM_BLOCK_DATA_SIZE;
    static final int UNIFORM_BUFFER = GLES30.GL_UNIFORM_BUFFER;
    static final int UNPACK_ALIGNMENT = GLES30.GL_UNPACK_ALIGNMENT;
    static final int UNPACK_ROW_LENGTH = GLES30.GL_UNPACK_ROW_LENGTH;
    public static final int UNSIGNED_BYTE = GLES30.GL_UNSIGNED_BYTE;
    static final int UNSIGNED_INT = GLES30.GL_UNSIGNED_INT;
    static final int VENDOR = GLES30.GL_VENDOR;
    public static final int VERSION = GLES30.GL_VERSION;
    static final int VERTEX_SHADER = GLES30.GL_VERTEX_SHADER;

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }

    private static String formatVersionString(String version) {
        if (version == null)
            return "";
        return version.startsWith("OpenGL ") ? version : "OpenGL " + version;
    }

    public static void initInfo() {
        vendor = nonNull(glGetString(VENDOR));
        renderer = nonNull(glGetString(RENDERER));
        version = formatVersionString(glGetString(VERSION));
        shadingLanguageVersion = nonNull(glGetString(SHADING_LANGUAGE_VERSION));
        maxTextureSize = glGetInteger(MAX_TEXTURE_SIZE);
        maxRenderbufferSize = glGetInteger(MAX_RENDERBUFFER_SIZE);
    }

    public static String contextDescription() {
        return "vendor=" + vendor
                + ", renderer=" + renderer
                + ", version=" + version
                + ", shadingLanguageVersion=" + shadingLanguageVersion;
    }

    static void glActiveTexture(int unit) {
        GLES30.glActiveTexture(unit);
    }

    static void glAttachShader(int program, int shader) {
        GLES30.glAttachShader(program, shader);
    }

    static void glBindBuffer(int target, int id) {
        GLES30.glBindBuffer(target, id);
    }

    static void glBindBufferBase(int target, int binding, int buffer) {
        GLES30.glBindBufferBase(target, binding, buffer);
    }

    public static void glBindFramebuffer(int target, int framebuffer) {
        GLES30.glBindFramebuffer(target, framebuffer);
    }

    static void glBindRenderbuffer(int target, int renderbuffer) {
        GLES30.glBindRenderbuffer(target, renderbuffer);
    }

    static void glBindTexture(int target, int texture) {
        GLES30.glBindTexture(target, texture);
    }

    static void glBindVertexArray(int id) {
        GLES30.glBindVertexArray(id);
    }

    static void glBlendEquation(int mode) {
        GLES30.glBlendEquation(mode);
    }

    static void glBlendFunc(int sfactor, int dfactor) {
        GLES30.glBlendFunc(sfactor, dfactor);
    }

    static void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) {
        GLES30.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
    }

    static void glBufferData(int target, int size, int usage) {
        GLES30.glBufferData(target, size, usage);
    }

    static void glBufferData(int target, ByteBuffer buffer, int usage) {
        GLES30.glBufferData(target, buffer, usage);
    }

    static void glBufferData(int target, FloatBuffer buffer, int usage) {
        GLES30.glBufferData(target, buffer, usage);
    }

    static void glBufferData(int target, IntBuffer buffer, int usage) {
        GLES30.glBufferData(target, buffer, usage);
    }

    static void glBufferData(int target, ShortBuffer buffer, int usage) {
        GLES30.glBufferData(target, buffer, usage);
    }

    static void glBufferSubData(int target, long offset, ByteBuffer buffer) {
        GLES30.glBufferSubData(target, offset, buffer);
    }

    static void glBufferSubData(int target, long offset, FloatBuffer buffer) {
        GLES30.glBufferSubData(target, offset, buffer);
    }

    static void glBufferSubData(int target, long offset, IntBuffer buffer) {
        GLES30.glBufferSubData(target, offset, buffer);
    }

    static void glBufferSubData(int target, long offset, ShortBuffer buffer) {
        GLES30.glBufferSubData(target, offset, buffer);
    }

    static int glCheckFramebufferStatus(int target) {
        return GLES30.glCheckFramebufferStatus(target);
    }

    static void glClear(int mask) {
        GLES30.glClear(mask);
    }

    static void glClearColor(float red, float green, float blue, float alpha) {
        GLES30.glClearColor(red, green, blue, alpha);
    }

    static void glCompileShader(int shader) {
        GLES30.glCompileShader(shader);
    }

    static int glCreateProgram() {
        return GLES30.glCreateProgram();
    }

    static int glCreateShader(int type) {
        return GLES30.glCreateShader(type);
    }

    static void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        GLES30.glColorMask(red, green, blue, alpha);
    }

    static void glCullFace(int mode) {
        GLES30.glCullFace(mode);
    }

    static void glDeleteBuffer(int id) {
        GLES30.glDeleteBuffers(id);
    }

    static void glDeleteFramebuffer(int framebuffer) {
        GLES30.glDeleteFramebuffers(framebuffer);
    }

    static void glDeleteProgram(int program) {
        GLES30.glDeleteProgram(program);
    }

    static void glDeleteRenderbuffer(int renderbuffer) {
        GLES30.glDeleteRenderbuffers(renderbuffer);
    }

    static void glDeleteShader(int shader) {
        GLES30.glDeleteShader(shader);
    }

    static void glDeleteTexture(int id) {
        GLES30.glDeleteTextures(id);
    }

    static void glDeleteVertexArray(int id) {
        GLES30.glDeleteVertexArrays(id);
    }

    static void glDepthFunc(int func) {
        GLES30.glDepthFunc(func);
    }

    static void glDepthMask(boolean flag) {
        GLES30.glDepthMask(flag);
    }

    static void glDetachShader(int program, int shader) {
        GLES30.glDetachShader(program, shader);
    }

    public static void glDisable(int cap) {
        GLES30.glDisable(cap);
    }

    static void glDrawArrays(int mode, int first, int count) {
        GLES30.glDrawArrays(mode, first, count);
    }

    static void glDrawArraysInstanced(int mode, int first, int count, int primcount) {
        GLES30.glDrawArraysInstanced(mode, first, count, primcount);
    }

    static void glDrawElements(int mode, int count, int type, long offset) {
        GLES30.glDrawElements(mode, count, type, offset);
    }

    public static void glEnable(int cap) {
        GLES30.glEnable(cap);
    }

    static void glEnableVertexAttribArray(int index) {
        GLES30.glEnableVertexAttribArray(index);
    }

    static void glFramebufferRenderbuffer(int target, int attachment, int renderbuffertarget, int renderbuffer) {
        GLES30.glFramebufferRenderbuffer(target, attachment, renderbuffertarget, renderbuffer);
    }

    static int glGenBuffer() {
        return GLES30.glGenBuffers();
    }

    static int glGenFramebuffer() {
        return GLES30.glGenFramebuffers();
    }

    static int glGenRenderbuffer() {
        return GLES30.glGenRenderbuffers();
    }

    static int glGenTexture() {
        return GLES30.glGenTextures();
    }

    static int glGenVertexArray() {
        return GLES30.glGenVertexArrays();
    }

    static void glGenerateMipmap(int target) {
        GLES30.glGenerateMipmap(target);
    }

    static int glGetActiveUniformBlocki(int program, int blockIndex, int pname) {
        return GLES30.glGetActiveUniformBlocki(program, blockIndex, pname);
    }

    public static int glGetError() {
        return GLES30.glGetError();
    }

    public static int glGetInteger(int pname) {
        return GLES30.glGetInteger(pname);
    }

    static String glGetProgramInfoLog(int program, int length) {
        return GLES30.glGetProgramInfoLog(program, length);
    }

    static int glGetProgrami(int program, int pname) {
        return GLES30.glGetProgrami(program, pname);
    }

    static String glGetShaderInfoLog(int shader, int length) {
        return GLES30.glGetShaderInfoLog(shader, length);
    }

    static int glGetShaderi(int shader, int pname) {
        return GLES30.glGetShaderi(shader, pname);
    }

    static String glGetString(int name) {
        return GLES30.glGetString(name);
    }

    static int glGetUniformBlockIndex(int program, String blockName) {
        return GLES30.glGetUniformBlockIndex(program, blockName);
    }

    static int glGetUniformLocation(int program, String name) {
        return GLES30.glGetUniformLocation(program, name);
    }

    static void glLinkProgram(int program) {
        GLES30.glLinkProgram(program);
    }

    static void glPixelStorei(int pname, int value) {
        GLES30.glPixelStorei(pname, value);
    }

    static ByteBuffer glMapBufferRange(int target, long offset, long length, int access) {
        return GLES30.glMapBufferRange(target, offset, length, access);
    }

    static boolean glUnmapBuffer(int target) {
        return GLES30.glUnmapBuffer(target);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, long offset) {
        GLES30.glReadPixels(x, y, width, height, format, type, offset);
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer buffer) {
        GLES30.glReadPixels(x, y, width, height, format, type, buffer);
    }

    static void glRenderbufferStorage(int target, int internalformat, int width, int height) {
        GLES30.glRenderbufferStorage(target, internalformat, width, height);
    }

    static void glRenderbufferStorageMultisample(int target, int samples, int internalformat, int width, int height) {
        GLES30.glRenderbufferStorageMultisample(target, samples, internalformat, width, height);
    }

    static void glShaderSource(int shader, String source) {
        GLES30.glShaderSource(shader, source);
    }

    static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int inputFormat, int inputType, ByteBuffer buffer) {
        GLES30.glTexImage2D(target, level, internalFormat, width, height, border, inputFormat, inputType, buffer);
    }

    static void glTexParameteri(int target, int pname, int value) {
        GLES30.glTexParameteri(target, pname, value);
    }

    static void glScissor(int x, int y, int width, int height) {
        GLES30.glScissor(x, y, width, height);
    }

    static void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int inputFormat, int inputType, ByteBuffer buffer) {
        GLES30.glTexSubImage2D(target, level, x, y, width, height, inputFormat, inputType, buffer);
    }

    static void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int inputFormat, int inputType, long offset) {
        GLES30.glTexSubImage2D(target, level, x, y, width, height, inputFormat, inputType, offset);
    }

    static void glUniform1f(int location, float value) {
        GLES30.glUniform1f(location, value);
    }

    static void glUniform1i(int location, int value) {
        GLES30.glUniform1i(location, value);
    }

    static void glUniform2f(int location, float v0, float v1) {
        GLES30.glUniform2f(location, v0, v1);
    }

    static void glUniform4fv(int location, float[] values) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            GLES30.glUniform4fv(location, stack.floats(values));
        }
    }

    static void glUniform4fv(int location, FloatBuffer values) {
        GLES30.glUniform4fv(location, values);
    }

    static void glUniformBlockBinding(int program, int blockIndex, int binding) {
        GLES30.glUniformBlockBinding(program, blockIndex, binding);
    }

    static void glUniformMatrix4fv(int location, boolean transpose, FloatBuffer value) {
        GLES30.glUniformMatrix4fv(location, transpose, value);
    }

    static void glUseProgram(int program) {
        GLES30.glUseProgram(program);
    }

    static void glVertexAttribDivisor(int index, int divisor) {
        GLES30.glVertexAttribDivisor(index, divisor);
    }

    static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        GLES30.glVertexAttribPointer(index, size, type, normalized, stride, offset);
    }

    static void glViewport(int x, int y, int width, int height) {
        GLES30.glViewport(x, y, width, height);
    }

    private GL() {}
}
