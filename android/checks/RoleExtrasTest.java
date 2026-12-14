package cn.suiwen.mobile;

public final class RoleExtrasTest {
    public static void main(String[] args) {
        String prior = "好感度：40/100\n服装：棕色围裙\n心理活动：我想读这封信。";
        String custom = "每次变化不超过 3 分。";
        RoleExtras all = RoleExtras.defaults(true,true,true,custom);
        assert RoleExtras.NONE.appendTo("你好",prior,false).equals("你好");
        assert RoleExtras.NONE.summary().equals("未启用");
        RoleExtras onlyText = RoleExtras.defaults(false,false,false,custom);
        assert onlyText.appendTo("你好",prior,false).endsWith(custom);
        assert !onlyText.appendTo("你好",prior,false).contains("服装");
        for (boolean repair : new boolean[]{false,true}) {
            String prompt = all.appendTo("最新输入",prior,repair);
            assert prompt.startsWith("最新输入") && prompt.endsWith(custom);
            assert prompt.contains(prior);
            assert prompt.contains("只补充") == repair;
        }

        String body = "*轻轻敲着信封* “这是你的信。”";
        String footer = "【角色状态】\n**好感度**：43/100\n服装：浅蓝衬衫\n心理活动：我有点好奇。";
        String text = body + "\n\n" + footer;
        for (int i=1;i<=footer.length();i++) {
            String snapshot = body + "\n\n" + footer.substring(0,i);
            assert all.bodyEnd(snapshot,false)==body.length() : snapshot;
        }
        int cut = all.bodyEnd(text,true);
        assert text.substring(0,cut).equals(body);
        RoleExtras.State state = all.new State(text.substring(cut));
        assert state.complete();
        assert state.format(true).equals("好感度：43/100\n服装：浅蓝衬衫\n心理活动：我有点好奇。");
        assert all.bodyEnd("“喜欢【晴天】吗？”",true)=="“喜欢【晴天】吗？”".length();
        assert all.bodyEnd(body+"\n- 好感度: 40%",true)==body.length();
        for (int bits=0;bits<8;bits++) {
            RoleExtras options = RoleExtras.defaults((bits&1)!=0,(bits&2)!=0,(bits&4)!=0,"");
            String display = options.new State(state.format(true)).format(true);
            assert display.contains("好感度") == options.items.get(0).enabled;
            assert display.contains("服装") == options.items.get(1).enabled;
            assert display.contains("心理活动") == options.items.get(2).enabled;
            String prompt = options.appendTo("你好",prior,false);
            assert prompt.contains("40/100") == options.items.get(0).enabled;
            assert prompt.contains("棕色围裙") == options.items.get(1).enabled;
            assert prompt.contains("我想读这封信") == options.items.get(2).enabled;
        }
        for (String invalid : new String[]{"101/100","-5","1.3","未知","1000"}) {
            RoleExtras.State partial=all.new State("服装：白衬衫\n好感度："+invalid);
            assert !partial.complete();
            assert partial.format(true).contains("好感度：未提供");
            partial.include("好感度：0\n心理活动：有点紧张。");
            assert partial.complete();
            assert partial.format(true).contains("0/100\n服装：白衬衫");
        }
        assert all.new State("好感度：100%").format(false).equals("好感度：100/100");
        RoleExtras.State compact = all.new State("好感度：37/100 服装：蓝围裙 心理活动：有点好奇。");
        assert compact.format(false).endsWith("服装：蓝围裙\n心理活动：有点好奇。");
        compact.include("好感度：55/100");
        assert compact.format(false).startsWith("好感度：37/100");
        assert all.bodyEnd("*抬头*【角色状态】",true)=="*抬头*".length();
        assert all.bodyEnd(body+"\n\n",false)==body.length();
        RoleExtras fields = new RoleExtras(java.util.List.of(
                new RoleExtras.Field("信任度","每次最多变化3分","30",true,true),
                new RoleExtras.Field("地点(A+B)","描述周边环境","邮局",true,false),
                new RoleExtras.Field("随身物品","手上拿了什么","信",false,false)),custom);
        assert RoleExtras.nameError("信任度",fields.items,-1)!=null;
        assert RoleExtras.nameError("信任度",fields.items,0)==null;
        assert RoleExtras.nameError("名称：值",fields.items,0)!=null;
        String first = fields.appendTo("你好","",false);
        assert first.contains("信任度：每次最多变化3分（初始值为30）");
        assert first.contains("初始值为邮局") && !first.contains("随身物品");
        String response = "“走吧。”\n【角色状态】\n地点(A+B)：码头\n信任度：33\n服装：毛衣";
        int end = fields.bodyEnd(response,true);
        assert response.substring(0,end).equals("“走吧。”");
        RoleExtras.State result = fields.new State(response.substring(end));
        assert result.complete();
        assert result.format(true).equals("信任度：33/100\n地点(A+B)：码头");
        String followup = fields.appendTo("继续",result.format(true),false);
        assert followup.contains("信任度：33/100") && followup.contains("码头");
        assert !followup.contains("初始值") && followup.endsWith(custom);
        assert fields.bodyEnd(body+"\n地点(A+B)：码头",true)==body.length();
        RoleExtras freeText = new RoleExtras(java.util.List.of(
                new RoleExtras.Field("好感度","用一个词描述","友善",true,false)),"");
        assert freeText.new State("好感度：友善").format(false).equals("好感度：友善");
        System.out.println("RoleExtras tests passed");
    }
}
