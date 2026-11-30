package com.example.one_stop_network.common.exception;

/**
 * 必须修改初始密码：账号由管理员创建（导入/手动新增）后首次登录，
 * 在完成改密前访问其它接口时抛出，前端据此跳转强制改密页。
 * 用独立类型是为了与普通 403（角色无权限）区分，避免误把用户踢回首页。
 */
public class PasswordChangeRequiredException extends BizException {

    public static final int CODE = 403;
    public static final String MESSAGE = "请先修改初始密码后再使用系统";

    public PasswordChangeRequiredException() {
        super(CODE, MESSAGE);
    }
}
