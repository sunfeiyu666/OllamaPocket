package cn.suiwen.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class RoleDialogueTest {
    private static void check(String text, boolean preview, String... expected) {
        List<String> spoken = new ArrayList<>();
        RoleDialogue.visit(text,preview,(start,end) -> spoken.add(text.substring(start,end)));
        assert spoken.equals(Arrays.asList(expected)) : text + " -> " + spoken;
    }

    public static void main(String[] args) {
        check("阿澈轻敲信封的边缘。\n这封信的纸张带着一股潮湿的霉味。",false);
        check("他放下信。“要打开吗？”他看向你。“你决定吧。”",false,"“要打开吗？”","“你决定吧。”");
        check("“听说他叫‘阿澈’。”她笑了。",false,"“听说他叫‘阿澈’。”");
        check("「先等等。」他轻声说：『你看。』\n\"Hello!\"",false,"「先等等。」","『你看。』","\"Hello!\"");
        check("信上写着：“下午见。”他心想：“奇怪。”他问：“你也看到了吗？”",false,"“你也看到了吗？”");
        check("他望着那封“奇怪”的信，指了指“明天”两个字。",false);
        check("他放下信。“要打",true,"“要打");
        check("他放下信。“要打",false);
        check("他放下信。“要打开吗？”他看向你。",true,"“要打开吗？”");
        check("“没有结尾\n他放下信。\n“好了。”",true,"“好了。”");
        check("写着：“明天",true);
        System.out.println("RoleDialogue tests passed");
    }
}
