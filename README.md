# hm-DianPing

一个基于 Spring Boot + MyBatis-Plus + Redis 的点评类后端项目，当前代码重点实现了短信登录、商铺查询与缓存、优惠券与秒杀下单、博客发布与热门博客查询等核心能力。

## 1. 项目概览

这个项目是一个典型的本地生活/点评服务后端，围绕以下几个业务域组织代码：

- 用户登录与登录态续期
- 商铺查询、分页查询、名称搜索
- 店铺分类查询
- 优惠券查询、普通券新增、秒杀券新增
- 秒杀下单
- 探店博客发布、个人博客查询、热门博客查询、点赞
- 图片上传与删除

从当前代码状态看，这个仓库更像是一个课程练手或阶段性实现版本，已经落地了部分核心链路，但仍有一些模块还停留在骨架阶段。

## 2. 技术栈

- Java 8
- Spring Boot 2.3.12.RELEASE
- Spring Web
- Spring Data Redis
- MyBatis-Plus 3.4.3
- MySQL 5.x 驱动
- Hutool 5.7.17
- Lombok
- Maven

## 3. 代码结构

```text
src/main/java/com/hmdp
├─ config        Spring MVC / MyBatis 配置
├─ controller    HTTP 接口层
├─ dto           接口出参与登录参数对象
├─ entity        数据库实体
├─ mapper        MyBatis-Plus Mapper
├─ service       业务接口
├─ service/impl  业务实现
└─ utils         缓存、登录态、ID 生成、拦截器等工具

src/main/resources
├─ application.yaml
├─ db/hmdp.sql
└─ mapper/VoucherMapper.xml
```

## 4. 当前已实现的业务能力

### 4.1 用户模块

入口控制器：`/user`

已实现：

- `POST /user/code` 发送短信验证码
- `POST /user/login` 验证码登录
- `GET /user/me` 获取当前登录用户
- `GET /user/info/{id}` 获取用户详情

实现细节：

- 手机号格式通过 `RegexUtils` 校验
- 验证码写入 Redis，key 为 `login:code:{phone}`，TTL 为 2 分钟
- 登录成功后生成 token，并将用户简要信息写入 Redis Hash
- 登录态 key 为 `login:token:{token}`，TTL 为 36000 秒
- 通过 `RefreshInterceptor` 在请求进入时刷新 token 有效期

当前缺口：

- `POST /user/logout` 仍是 TODO，尚未真正清理登录态

### 4.2 商铺模块

入口控制器：`/shop`

已实现：

- `GET /shop/{id}` 根据 id 查询商铺
- `POST /shop` 新增商铺
- `PUT /shop` 更新商铺
- `GET /shop/of/type` 根据类型分页查询
- `GET /shop/of/name` 根据名称模糊搜索

实现细节：

- 商铺详情查询走 `ShopServiceImpl.queryById`
- 当前启用了 `CacheClient.queryWithLogicalExpire(...)`
- 更新商铺时先更新数据库，再删除 Redis 中对应缓存

缓存相关设计：

- 商铺缓存 key：`cache:shop:{id}`
- 商铺逻辑过期重建锁：`lock:shop:{id}`
- 提供了缓存穿透和逻辑过期两套实现思路
- 当前真正启用的是逻辑过期方案

### 4.3 店铺分类模块

入口控制器：`/shop-type`

已实现：

- `GET /shop-type/list` 按 `sort` 升序查询店铺分类列表

### 4.4 优惠券与秒杀模块

入口控制器：

- `/voucher`
- `/voucher-order`

已实现：

- `POST /voucher` 新增普通优惠券
- `POST /voucher/seckill` 新增秒杀券
- `GET /voucher/list/{shopId}` 查询店铺优惠券列表
- `POST /voucher-order/seckill/{id}` 秒杀下单

实现细节：

- 新增秒杀券时，会同时写入 `tb_voucher` 和 `tb_seckill_voucher`
- 秒杀库存会同步写入 Redis：`seckill:stock:{voucherId}`
- 秒杀下单逻辑包含：
  - 秒杀时间窗口校验
  - 库存校验
  - 一人一单校验
  - 基于数据库条件更新的扣减库存
  - 基于 Redis 的全局唯一订单 ID 生成

并发控制方式：

- 按用户维度 `synchronized(userId.toString().intern())`
- 再通过 Spring AOP 代理调用事务方法 `createVoucherOrder`

### 4.5 博客模块

入口控制器：`/blog`

已实现：

- `POST /blog` 发布博客
- `PUT /blog/like/{id}` 博客点赞数 +1
- `GET /blog/of/me` 查询当前用户博客
- `GET /blog/hot` 查询热门博客

实现细节：

- 发布博客时会从 `UserHolder` 取当前登录用户
- 热门博客按 `liked` 倒序查询
- 热门博客结果会补充作者昵称和头像

当前限制：

- 点赞目前只做了数据库 `liked = liked + 1`，没有防重复点赞逻辑
- `IBlogService` / `BlogServiceImpl` 目前还比较轻，业务更多直接写在控制器里

### 4.6 文件上传模块

入口控制器：`/upload`

已实现：

- `POST /upload/blog` 上传博客图片
- `GET /upload/blog/delete` 删除博客图片

实现细节：

- 文件名使用 UUID 重命名
- 按 hash 结果分层落盘，避免单目录文件过多
- 上传目录来自 `SystemConstants.IMAGE_UPLOAD_DIR`

当前配置中的图片目录为：

```text
D:\Pj-java\develp\nginx-1.18.0\html\hmdp\imgs\
```

如果你在另一台机器上运行，需要手动改成自己的本地目录。

## 5. 当前未完成或仅有骨架的部分

以下代码已经建好了类，但业务还未真正实现：

- `FollowController`
- `FollowServiceImpl`
- `BlogCommentsController`
- `BlogCommentsServiceImpl`

另外还有几个明显的阶段性痕迹：

- `logout` 未实现
- 博客点赞是简化版
- 测试代码较旧，和当前业务代码并不同步

## 6. 登录态与拦截器设计

### `RefreshInterceptor`

职责：

- 从请求头 `authorization` 中读取 token
- 从 Redis 取回用户信息
- 将用户信息保存到 `UserHolder`
- 刷新 token TTL

### `LoginInterceptor`

职责：

- 校验 `UserHolder` 中是否已有登录用户
- 未登录直接返回 401

放行路径包括：

- `/user/code`
- `/user/login`
- `/blog/hot`
- `/shop/**`
- `/shop-type/**`
- `/upload/**`
- `/voucher/**`

## 7. Redis 设计

当前代码里显式使用到的 Redis key 前缀如下：

| key 前缀 | 说明 |
| --- | --- |
| `login:code:` | 登录验证码 |
| `login:token:` | 登录用户 token |
| `cache:shop:` | 商铺缓存 |
| `lock:shop:` | 商铺重建锁 |
| `seckill:stock:` | 秒杀库存 |
| `blog:liked:` | 预留的博客点赞集合 key |
| `feed:` | 预留的 feed key |
| `shop:geo:` | 预留的 GEO key |
| `sign:` | 预留的签到 key |

可以看出项目后续规划里还包括：

- 博客点赞集合化
- 关注推送流
- 商铺 GEO 检索
- 用户签到

但这些能力在当前版本中尚未完整落地。

## 8. 全局唯一 ID 方案

`RedisIdWorker` 使用“时间戳 + 当日自增序号”的方式生成订单 ID：

- 高位：当前时间戳相对固定起始时间的偏移量
- 低位：Redis 自增序列

这种方案适合：

- 分布式场景下生成趋势递增 ID
- 避免数据库自增主键成为热点

## 9. 数据库

初始化 SQL 文件位于：

- `src/main/resources/db/hmdp.sql`

当前脚本中包含的核心表有：

- `tb_user`
- `tb_user_info`
- `tb_shop`
- `tb_shop_type`
- `tb_voucher`
- `tb_seckill_voucher`
- `tb_voucher_order`
- `tb_blog`
- `tb_blog_comments`
- `tb_follow`
- `tb_sign`

## 10. 本地运行说明

### 10.1 环境要求

- JDK 8
- Maven 3.6+
- MySQL 5.7/8.x
- Redis 6.x 或兼容版本

### 10.2 导入数据库

执行：

```text
src/main/resources/db/hmdp.sql
```

创建并初始化 `hmdp` 数据库。

### 10.3 修改配置

编辑：

- `src/main/resources/application.yaml`

当前默认配置为：

- 服务端口：`8081`
- MySQL：`127.0.0.1:3306/hmdp`
- MySQL 用户名：`root`
- MySQL 密码：`1234`
- Redis：`192.168.88.131:6379`
- Redis 密码：`123321`

如果你的环境不同，必须先改掉。

### 10.4 启动项目

```bash
mvn spring-boot:run
```

或在 IDE 中直接运行：

- `com.hmdp.HmDianPingApplication`

## 11. 当前已知问题

### 11.1 本地测试环境需要 JDK，不是 JRE

我在当前环境执行 `mvn test` 时失败，报错是：

```text
No compiler is provided in this environment. Perhaps you are running on a JRE rather than a JDK?
```

这说明运行 Maven 编译/测试时需要安装并配置 JDK。

### 11.2 测试代码和当前业务实现不同步

测试类 `HmDianPingApplicationTests` 调用了：

- `shopService.saveShop2Redis(1L, 10L)`

但这段方法在 `ShopServiceImpl` 中已经被注释掉了，所以即便本机换成 JDK，测试代码本身也需要同步调整。

### 11.3 部分配置不适合直接开源

当前仓库里直接写入了本地环境配置，包括：

- MySQL 用户名/密码
- Redis 地址/密码
- 本机图片上传目录

如果你准备长期公开维护，建议改成：

- `application-example.yaml`
- 环境变量
- 启动参数

## 12. 适合下一步继续完善的方向

如果后续继续做这个项目，比较自然的演进顺序是：

1. 实现登出逻辑，补齐登录闭环
2. 完成关注、评论、点赞去重等社交能力
3. 把店铺分类也接入 Redis 缓存
4. 为秒杀下单补充更稳妥的分布式锁/异步下单方案
5. 整理配置文件，移除硬编码敏感信息
6. 修复并补齐测试

## 13. 总结

这是一个已经具备基础业务闭环的点评类后端项目，亮点主要在：

- Redis 验证码登录
- Token 登录态续期
- 商铺缓存重建思路
- 秒杀下单流程
- Redis 全局唯一 ID

同时它也保留了很明显的“阶段性实现”痕迹，适合继续用来做：

- Redis 实战练习
- Spring Boot 后端练手
- 秒杀/缓存/登录态管理的学习项目

