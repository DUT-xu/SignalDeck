# 自选股

## WATCH-01 关系与名额

一个用户与一个完整 thscode 只保留一条关系。沪深北 A 股和允许的指数共用 100 个有效名额。slotNo 标识名额，sortOrder 表示顺序。取消后释放名额，历史行与当前有效条目分开。浏览器访客与服务端账号分开。备注最多 500 个 Java 字符单元，编辑时去除首尾空白。加入价可能为空，无法计算关注以来表现时显示缺失。

## WATCH-02 首次同步

GET /api/watchlist 返回 owner、initialized、version 和 items。先核对 owner。未初始化账号可以通过 POST /api/watchlist/import 导入旧列表，按首次出现顺序去重，验证完整代码及目录。已初始化账号即使清空也不能自动重新导入。手动 add 可尝试取加入价，历史导入不补造加入价。

## WATCH-03 写入冲突

POST /api/watchlist/{add|remove|edit|sort|import} 携带版本字符串。添加和导入先在事务外做目录核验等操作，再在事务内锁定有效用户行、重读状态并校验。已存在时重复加、已不存在时重复删、已初始化后重复导入可直接返回现状。其他写入若版本冲突返回业务码 40900，前端重新同步，不覆盖另一设备修改。名额已满为 40901。两个设备同时添加第 100 只，最终有效记录不得超过 100，不能假设失败方必定收到名额错误。

## WATCH-04 分组排序

置顶组先于普通组。edit 同时提交 pinned 和 remark。sort 提交完整代码排列，长度、唯一性、成员和各槽位的置顶属性均须一致。拖动和上下移遵循同一规则。例：甲置顶，乙丙普通，甲丙乙合法，乙甲丙非法。改变分组先走 edit。

## WATCH-05 自选资讯成员同步

[自选资讯](../../signaldeck-front/src/NewsCenter.vue) 复用当前自选版本。名单改变立即重新匹配，移除所选股票时恢复全部自选，详情不再关联任何成员时关闭。进入、恢复前台、刷新和前台每 30 秒核对名单，隐藏或离开时停止定时核对。支持 BroadcastChannel 时，登录用户增删和首次导入成功后仅广播变更信号，接收页用当前会话重新获取名单。预览仅随本页自选变化。

**核对入口** [事务逻辑](../../src/main/java/com/hui/signaldeck/service/impl/WatchlistService.java) · [约束](../../doc/sql/user_watchlist.sql) · [前端同步](../../signaldeck-front/src/useWatchlist.ts) · [拖动](../../signaldeck-front/src/useWatchDrag.ts) · [并发及导入测试](../../src/test/java/com/hui/signaldeck/service/impl/WatchlistServiceTest.java) · [冲突和切号测试](../../signaldeck-front/tests/watchlist.test.js)。
