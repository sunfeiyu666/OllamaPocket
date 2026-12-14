package cn.suiwen.mobile;

import org.json.*;

public final class StreamBufferTest {
    private static JSONObject frame(String answer,String thought) throws JSONException {
        return new JSONObject().put("text",answer).put("thinking",thought);
    }
    public static void main(String[] args) throws Exception {
        StreamBuffer stream=new StreamBuffer();
        stream.accept(frame("你好🌙","已思考💡"),true);
        assert stream.cursor().toString().equals("[3,4]");
        stream.accept(frame("","").put("cursor",stream.cursor()),true);
        stream.accept(frame("，朋友",""),false);
        assert stream.answer().equals("你好🌙，朋友") && stream.thoughts().equals("已思考💡");
        try {
            stream.accept(frame("错误","").put("cursor",new JSONArray("[3,4]")),true);
            throw new AssertionError("Accepted stale cursor");
        } catch(java.io.IOException expected) {}
        assert stream.answer().equals("你好🌙，朋友");
        stream.accept(frame("你好🌙，朋友","已思考💡"),true);
        assert stream.answer().equals("你好🌙，朋友");
        stream.accept(frame("","").put("cursor",new JSONArray("[0,0]")),true);
        stream.accept(frame("完整重放","继续"),false);
        assert stream.answer().equals("完整重放") && stream.thoughts().equals("继续");
        System.out.println("StreamBuffer tests passed");
    }
}
