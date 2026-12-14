package cn.suiwen.mobile;

import android.content.SharedPreferences;
import java.util.*;

/** One idea per topic, shuffled without replacement across chat sessions. */
final class Suggestions {
    private static final String[][] TOPICS = {
        {
            "用走迷宫的例子解释强化学习", "用生活中的例子讲清贝叶斯定理", "为什么飞机能飞起来？",
            "用一张表对比机器学习和深度学习", "解释一下大模型是怎么记住上下文的",
            "为什么天黑后天空不是亮的？", "用排队买票的例子解释多线程",
            "用奶茶店的例子讲清供需关系", "为什么手机电池越用越不耐用？", "把量子纠缠讲给初学者听"
        },
        {
            "帮我安排一周的学习计划", "帮我设计一份期末复习清单", "教我用 Python 整理下载文件夹",
            "带我做一次五分钟的英语口语练习", "给我三个提高专注力的小练习",
            "用表格帮我做一份每月预算", "帮我准备一次模拟面试", "给我出三道练习逻辑推理的题",
            "帮我做一份周末短途旅行清单", "教我怎么精读一篇英文论文"
        },
        {
            "写一个结局反转的校园故事", "帮我给读书分享会想五个名字", "用一句话描写雨后的城市",
            "为我的第一期播客写一段开场白", "设计一个两个人就能玩的文字游戏",
            "以猫的视角写一篇日记", "给我三个适合新手的编程项目", "帮我构思一个科幻短片的开头",
            "写一封寄给五年后自己的信", "如果地球停止自转一天会怎样？"
        }
    };

    static List<String> next(SharedPreferences prefs) {
        List<String> result = new ArrayList<>();
        SharedPreferences.Editor edit = prefs.edit();
        for (int i = 0; i < TOPICS.length; i++) {
            String key = "topic" + i;
            String remaining = prefs.getString(key, "");
            if (remaining.isEmpty()) {
                List<String> order = new ArrayList<>(Arrays.asList(TOPICS[i]));
                Collections.shuffle(order);
                if (order.get(0).equals(prefs.getString(key + "Last", ""))) Collections.swap(order, 0, 1);
                remaining = String.join("\n", order);
            }
            int split = remaining.indexOf('\n');
            String idea = split < 0 ? remaining : remaining.substring(0, split);
            edit.putString(key, split < 0 ? "" : remaining.substring(split + 1));
            edit.putString(key + "Last", idea);
            result.add(idea);
        }
        edit.apply();
        Collections.shuffle(result);
        return result;
    }
}
