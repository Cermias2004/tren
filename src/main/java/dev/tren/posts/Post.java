package dev.tren.posts;

import java.util.List;

public class Post {
    private final String did;
    private final String rkey;
    private final long timeUs;
    private final List<String> languages;
    private final String text;

    public Post(String did, String rkey, long timeUs, List<String> languages, String text) {
        this.did = did;
        this.rkey = rkey;
        this.timeUs = timeUs;
        this.languages = languages;
        this.text = text;
    }

    public String did() {
        return did;
    }

    public String rkey() {
        return rkey;
    }

    public long timeUs() {
        return timeUs;
    }

    public List<String> languages() {
        return languages;
    }

    public String text() {
        return text;
    }
}
