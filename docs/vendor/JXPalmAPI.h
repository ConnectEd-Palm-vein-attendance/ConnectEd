#ifndef JXPALMAPI_H
#define JXPALMAPI_H

#include <stdint.h>

#ifdef PVAPI
#undef PVAPI
#endif

#if defined(_WIN32) || defined(_WIN64)
#	define PVAPI __declspec( dllexport )
#	define PVCALL __stdcall
#elif defined(__linux__)
#	define PVAPI   __attribute ((visibility("default")))
#	define PVCALL
#else
#	define PVAPI
#	define PVCALL
#endif

#define PALM_RAW_SIZE   (102400)
#define PALM_VER_SIZE   (40960)
#define PALM_REG_SIZE   (10240)

#define PALM_THRESH     (65)


#define PALM_OK                   (0)
#define PALM_ERR                  (-1)
#define PALM_ERR_NO_DEVICE        (-2)
#define PALM_ERR_NULL_PTR         (-3)
#define PALM_ERR_PARAM            (-4)
#define PALM_ERR_UNSUPPORT        (-5)
#define PALM_ERR_HANDLE           (-7)
#define PALM_ERR_NO_PALM          (-8)
#define PALM_ERR_MEM              (-9)
#define PALM_ERR_EXTRACT_FEAT     (-13)
#define PALM_ERR_BROKEN_FEAT      (-15)
#define PALM_ERR_OPEN_DEV         (-19)
#define PALM_ERR_USB_INIT         (-40)
#define PALM_ERR_USB_PERMISION    (-41)
#define PALM_ERR_USB_TIMEOUT      (-42)
#define PALM_ERR_USB_BROKEN_PKT   (-43)
#define PALM_ERR_USB_TRANSFER     (-44)
#define PALM_ERR_USB_UNKNOWN      (-45)
#define PALM_ERR_FILE_NOT_FOUND   (-60)


#ifdef __cplusplus
extern "C" {
#endif

/*
 * function: 获取SDK的版本号
 * version[out]: 版本号缓冲区，不小于64字节
 * size[in]: 版本号缓冲区的大小，不小于64
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_GetVersion(char* version, int size);


/*
 * function: 初始化SDK
 * max_user_num[in]: 最大用户数，不需要1：N比对时，可以传0，最大10000
 * pHandle[out]: 待返回的句柄指针
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_Init(int32_t max_user_num, void **pHandle);

/*
 * function: 释放SDK
 * handle[in]: 句柄指针
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_Terminate(void *handle);

/*
 * function: 获取连接的设备数量
 * pDevcnt: 设备数量指针
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_GetDeviceCount(int *pDevcnt);

/*
 * function: 打开设备
 * index[in]: 设备编号，默认传0，需要打开PV910B设备时传1
 * pHandle[int]: 句柄指针
 * return: 成功返回0，失败返回错误码
 * other: PV910A的USB[VID, PID]为[0xA7A9, 0x0617], index传0打开PV910A设备， 默认均为PV910A设备
 *        PV910B的USB[VID, PID]为[0xA7A9, 0x0618], index传1打开PV910B设备
 *        PV915的USB[VID, PID]为[0xA7A9, 0x0619], index传2打开PV915设备
*/
PVAPI int PVCALL JXPalm_OpenDevice(int index,void *handle);


/*
 * function: 关闭设备
 * handle[in]: 句柄指针
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_CloseDevice(void* handle);

/*
 * function: 获取配置参数
 * handle[in]: 句柄指针
 * paramCode[in]: 参数码，目前支持的参数码为：1,2,1103, 10010,2004,3001
 * paramValue[out]: 对应参数码的配置信息缓冲区
 * pSize[in/out]: 传入的时配置信息缓冲区的大小，调用成功后该数值修改为实际配置信息的大小
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_GetParameter(void* handle, int paramCode, unsigned char* paramValue, int* pSize);

/*
 * function: 设置配置参数
 * handle[in]: 句柄指针
 * paramCode[in]: 参数码，目前支持的参数码为2004,3001
 * paramValue[out]: 对应参数码的配置信息缓冲区
 * pSize[in]: 传入的时配置信息缓冲区的大小
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_SetParameter(void* handle, int paramCode, unsigned char* paramValue, int* pSize);


/*
 * function: 检测手掌的高度
 * handle[in]: 句柄指针
 * pDist[out]: 手掌距离指针，有效距离30-400mm,大于等于400认为未检测到手掌
 * return: 成功返回0，失败返回错误码
 * other: 手掌距离测量存在±10mm的误差，仅作为参考使用，一般手掌距离在80-150mm范围内可以进行掌静脉图像的采集和识别
*/
PVAPI int PVCALL JXPalm_GetPalmHeight(void* handle, int32_t *pDist);

/*
 * function: 采集掌静脉图像并提取特征
 * handle[in]: 句柄指针
 * pImgBuf[out]: 图像缓冲区指针，需要申请不小于640*480大小的缓冲区
 * imgBufLen[in]: 图像缓冲区大小，不小于640*480
 * cap_type[in]: 采集类型, 1：表示采集原始特征，2：表示采集识别特征，其他参数无效
 * pRawFeatBuf[out]: 原始特征缓冲区指针，不小于102400字节
 * pRawFeatSize[in/out]: 输入为原始特征缓冲区大小，输出为实际原始特征大小
 * pVerFeatBuf[out]: 识别特征缓冲区指针，不小于40960字节
 * pVerFeatSize[in/out]: 输入为识别特征缓冲区大小，输出为实际识别特征大小
 * pQuality[out]: 手掌图像质量评分，不低于80分为有效图像
 * pPalmRect[out]: 手掌有效区域ROI,外部调用时需为该指针分配不低于8个int数据的空间
 * pReserved[]: 保留参数
 * return: 成功返回0，失败返回错误码
 * other: 外部可直接调用本接口，如果手掌不在有效距离内，本接口不会返回任何特征和图像，返回相应错误码
*/
PVAPI int PVCALL JXPalm_CapturePalmImageAndTemplate(void * handle, unsigned char *img_buf,  int img_buf_len, int cap_type,
        unsigned char *raw_buf,  int * raw_buf_size, unsigned char *ver_buf,  int * ver_buf_size, int *quality, int *palm_roi);

/*
 * function: 计算识别特征和注册特征的相似度
 * handle[in]: 句柄指针
 * pRegFeat[in]: 注册特征缓冲区
 * regFeatSize[in]: 注册特征缓冲区大小
 * pVerFeat[in]: 识别特征缓冲区
 * verFeatSize[in]: 识别特征缓冲区大小
 * pScore[out]: 相似度分数，超过65分可以判定为同一手掌
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_Verify(void* handle, unsigned char* reg_feat, int reg_feat_size, unsigned char* ver_feat, int ver_feat_size, float *pScore);


/*
 * function: 将5个原始特征合成为1个注册特征
 * handle[in]: 句柄指针
 * pRawFeats[in]: 待合成的原始特征列表，默认需要传入5个原始特征
 * rawCnt[in]: 原始特征的数量
 * pRegFeat[out]: 合成后的注册特征缓冲区
 * pRegSize[in/out]: 输入参数为注册缓冲区的大小，输出参数为实际注册特征的大小
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_MergeTemplates(void *handle,unsigned char **pRawFeats,int rawCnt,unsigned char* pRegFeat,int *pRegSize);


/*
 * function: 向用户库中添加一个掌静脉
 * handle[in]: 句柄指针
 * user_id: 用户ID, 大于0的整数，不能为0
 * reg_feat: 注册特征
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_addUser(void *handle, int32_t user_id, uint8_t *reg_feat);

/*
 * function: 删除指定用户的掌静脉
 * handle[in]: 句柄指针
 * user_id: 用户ID
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_delUser(void *handle,int32_t user_id);

/*
 * function: 清空库中的掌静脉数据
 * handle[in]: 句柄指针
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_clearUsers(void *handle);

/*
 * function: 获取当前库中的掌静脉数量
 * handle[in]: 句柄指针
 * user_cnt[out]: 掌静脉数量的指针
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_getUserCount(void *handle, int32_t *user_cnt);

/*
 * function: 获取指定用户的掌静脉特征
 * handle[in]: 句柄指针
 * user_id[in]: 用户ID
 * reg_feat[out]: 特征缓冲区，保存特定用的掌静脉特征
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_queryUser(void *handle, int32_t user_id, uint8_t *reg_feat);

/*
 * function: 获取库中的用户列表
 * handle[in]: 句柄指针
 * user_id_list[out]: 用户ID列表缓冲区
 * max_cnt[in/out]: 传入时代表最大可容纳的用户数，传出代表实际获取的用户数
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_getUserList(void *handle, int32_t *user_id_list, int32_t* max_cnt);

/*
 * function: 在库中进行掌静脉特征的比对
 * handle[in]: 句柄指针
 * ver_feat[in]: 掌静脉比对特征
 * max_id[out]: 比对得分最高的用户ID
 * max_score[out]: 比对得分最高的分数，0-100， 超过65分可以认定识别通过
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_identity(void *handle, uint8_t *ver_feat, int32_t* max_id, float *max_score);


/*
 * function: 在库中搜索，获取TOP5比对成功的用户ID和分数
 * others: 本功能后续支持
 * handle[in]: 句柄指针
 * ver_feat[in]: 掌静脉比对特征
 * id_list[out]: 比对得分最高的用户ID，得分从高到低排序
 * score_list[out]: 对应的匹配分数，0-100， 超过65分可以认定识别通过
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_multiIdentity(void *handle, uint8_t *ver_feat, int32_t *id_list, float *score_list);


/*
 * function: 仅读取图像
 * handle[in]: 设备句柄指针
 * pImgBuf[out]: 图像缓冲区指针，不小于640*480字节
 * bufSize[in]: 缓冲区大小， 不小于640*480
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_GetImg(void* handle, uint8_t *pImgBuf, int32_t bufSize);


/*
 * function: 快速匹配方法
 * handle[in]: 设备句柄指针
 * reg_list[in]: 注册特征缓冲区列表
 * reg_num[in]: 注册特征数量
 * ver_feat[in]: 比对特征缓冲区
 * idx[out]: 最高匹配分数所在用户的索引
 * score[out]: 最高匹配分数
 * return: 成功返回0，失败返回错误码
*/
PVAPI int PVCALL JXPalm_FastMatch(void* handle, uint8_t **reg_list, int32_t reg_num, uint8_t *ver_feat, int32_t *idx, float *score);



/*
 * function: 从原始图像中提取原始特征
 * handle[in]: 设备句柄指针
 * pImgBuf[in]: 图像缓冲区指针，不小于640*480字节
 * imgBufSize[in]: 图像缓冲区大小
 * pRawFeatBuf[out]: 原始特征缓冲区
 * rawFeatSzie[in]: 原始特征缓冲区大小
 * pPalmRect[out]: 手掌有效区域，需要申请不小于8个int数值的空间
 * pQuality[out]: 手掌图像质量
 * return: 成功返回0，失败返回错误码
 * other: 本接口暂不开放
*/
PVAPI int PVCALL JXPalm_GetRawFeat(void* handle, uint8_t *pImgBuf, int32_t imgBufSize, uint8_t *pRawFeatBuf, int32_t rawFeatSize,
        int32_t *pPalmRect, int32_t *pQuality);

/*
 * function: 从原始图像中提取识别特征
 * handle[in]: 设备句柄指针
 * pImgBuf[in]: 图像缓冲区指针，不小于640*480字节
 * imgBufSize[in]: 图像缓冲区大小
 * pVerFeatBuf[out]: 识别特征缓冲区
 * verFeatSzie[in]: 识别特征缓冲区大小
 * pPalmRect[out]: 手掌有效区域，需要申请不小于8个int数值的空间
 * pQuality[out]: 手掌图像质量
 * return: 成功返回0，失败返回错误码
 * other: 本接口暂不开放
*/
PVAPI int PVCALL JXPalm_GetVerFeat(void* handle, uint8_t *pImgBuf, int32_t imgBufSize, uint8_t *pVerFeatBuf, int32_t verFeatSize,
        int32_t *pPalmRect, int32_t *pQuality);

/*
 * function: 暂不支持
*/
PVAPI int PVCALL JXPalm_GrabROIImg(void *handle, uint8_t* img_buf, int32_t *palm_roi, int32_t *pquality, uint8_t *roi_img_buf, uint8_t* key_buf);

/*
 * function: 暂不支持
*/
PVAPI int PVCALL JXPalm_GetVerFeatFromROIImg(void *handle, uint8_t *roi_img_buf, uint8_t *key_buf, int32_t quality, uint8_t *feat_buf, int32_t buf_size);

/*
 * function: 暂不支持
 */
PVAPI int PVCALL JXPalm_GetMark(void *handle, uint8_t *img_buf, int32_t *marks);



#ifdef __cplusplus
}
#endif

#endif
