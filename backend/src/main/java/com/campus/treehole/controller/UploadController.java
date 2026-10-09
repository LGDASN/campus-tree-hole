package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.UploadResponse;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.service.UploadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片上传接口（《接口文档.md》3.2.1）。
 *
 * <p><b>⭐⭐ 这是本项目最重要的隐私保护接口</b>：手机照片默认写入 GPS 坐标，
 * 不剥离就等于"匿名发一张宿舍照片，任何人下载原图即可定位到楼栋"。
 */
@Slf4j
@Tag(name = "04. 上传", description = "图片上传（强制剥离 EXIF）")
@RestController
@RequestMapping("/upload")
@RequireLogin
@RequiredArgsConstructor
public class UploadController {

    private final UploadService uploadService;

    /**
     * 上传图片 —— {@code POST /upload/image}（3.2.1）。
     *
     * <p><b>请求为 {@code multipart/form-data}</b>，字段名 {@code file}。
     *
     * <p><b>⚠️ 不要在这里做任何校验或处理</b>：MIME 探测、大小限制、EXIF 剥离
     * 全部在 {@code UploadService} 内完成。Controller 只负责接收与返回
     * （《项目结构文档.md》2.2 职责边界）。
     */
    @Operation(summary = "上传图片（强制剥离 EXIF）",
            description = """
                    上传图片，**服务端强制剥离 EXIF**（尤其 GPS 坐标），生成缩略图，返回相对路径。

                    **⭐ 这是本项目最重要的隐私保护接口**：
                    手机拍摄的照片默认写入 GPS 坐标、设备型号、拍摄时间。
                    若原样存储，用户匿名发一张宿舍照片，**任何人下载原图就能定位到具体楼栋** ——
                    这会让整套匿名机制失效（昵称随机、身份隔离做得再好，一张照片就足以定位到人）。

                    **格式**：`multipart/form-data`，字段名 `file`，单张 ≤10MB。

                    **支持**：JPEG / PNG / GIF。**不支持 WebP** ——
                    服务端需要解码后重编码才能可靠剥离元数据，而 JDK 自带解码器不支持 WebP。
                    *宁可用不了某种格式，也不能让带 GPS 的图绕过剥离。*

                    **服务端按文件真实类型判断，不认扩展名**：把 `.exe` 改名成 `.jpg` 会被拒绝。

                    **剥离失败会直接拒绝该图**（返回 `20005`），不会"放行后标记"——
                    这是不可逆的风险，与"用户体验下降"完全不对等。

                    **返回相对路径**（如 `/uploads/2026/11/a1b2c3d4.jpg`），前端拼接 `baseURL`；
                    换机器/换域名不用改库。
                    """)
    @PostMapping("/image")
    public Result<UploadResponse> uploadImage(@RequestParam("file") MultipartFile file) {
        return Result.success(uploadService.upload(file));
    }
}
