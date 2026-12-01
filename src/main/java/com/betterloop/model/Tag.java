package com.betterloop.model;

/**
 * 标签：预置标签 + 用户自定义标签。
 */
public record Tag(String name, boolean preset) {

    public Tag {
        name = name == null ? "" : name.trim();
    }

    public static Tag custom(String name) {
        return new Tag(name, false);
    }
}
