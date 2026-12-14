package cn.suiwen.mobile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;

/** Each generation owns its text across network changes. Python counts Unicode code points. */
final class StreamBuffer {
    private final StringBuilder text=new StringBuilder(), thinking=new StringBuilder();

    JSONArray cursor() {
        return new JSONArray().put(text.codePointCount(0,text.length()))
                .put(thinking.codePointCount(0,thinking.length()));
    }

    void accept(JSONObject frame,boolean first) throws JSONException,IOException {
        String answer=frame.getString("text"), thought=frame.getString("thinking");
        if(first) {
            JSONArray from=frame.optJSONArray("cursor");
            if(from==null || (from.optInt(0,-1)==0 && from.optInt(1,-1)==0)) {
                // 1.9 and a server declining a cursor both replay the whole response.
                text.setLength(0);
                thinking.setLength(0);
            } else {
                JSONArray expected=cursor();
                if(from.length()!=2 || from.optInt(0,-1)!=expected.getInt(0)
                        || from.optInt(1,-1)!=expected.getInt(1)) throw new IOException("续接位置不一致");
            }
        }
        if(text.length()+thinking.length()+answer.length()+thought.length()>256000)
            throw new IOException("响应过长");
        text.append(answer);
        thinking.append(thought);
    }

    String answer() { return text.toString(); }
    String thoughts() { return thinking.toString(); }
}
