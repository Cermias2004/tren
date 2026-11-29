package dev.tren;
import java.util.List;

public class Post {
    String did;
    String rkey;
    long time_us;
    List<String> lang;
    String text;

    Post(String did, String rkey, long time_us, List<String> lang, String text) {
        this.did = did;
        this.rkey = rkey;
        this.time_us = time_us;
        this.lang = lang;
        this.text = text;
    }
}
