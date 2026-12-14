package cn.suiwen.mobile;

/** Replay cumulative snapshots one character at a time, including incomplete tags. */
public class AnswerPartsTest {
    public static void main(String[] args) {
        String raw = "<thought>测试片段</thought>*抬头* 你好";
        for (int i=0; i<raw.length(); i++) {
            AnswerParts step = new AnswerParts(raw.substring(0,i), "", false);
            assert "*抬头* 你好".startsWith(step.answer) : step.answer;
            assert "测试片段".startsWith(step.thinking) : step.thinking;
        }
        AnswerParts end = new AnswerParts(raw,"",true);
        assert end.tagged && end.thinking.equals("测试片段") && end.answer.equals("*抬头* 你好");
        AnswerParts multiple = new AnswerParts("甲<think>一</think>乙<THOUGHT>二</THOUGHT>丙","原生",true);
        assert multiple.answer.equals("甲乙丙") && multiple.thinking.equals("原生\n一\n二");
        assert new AnswerParts("3 < 4", "", true).answer.equals("3 < 4");
        String literal = "`<thought>`\n```\n<think>example</think>\n```";
        assert new AnswerParts(literal,"",true).answer.equals(literal);
        assert new AnswerParts("<thought>测试", "", true).answer.isEmpty();
        System.out.println("AnswerParts tests passed");
    }
}
