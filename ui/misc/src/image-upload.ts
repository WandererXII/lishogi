import { type ImageUploadTexts, initImageUpload, maxImageSize } from 'common/image-upload';
import { i18n, i18nFormat } from 'i18n';

export const imageUploadTexts = (): ImageUploadTexts => ({
  label: i18n('chooseFileOrDrag'),
  hint: i18nFormat('uploadHintX', maxImageSize),
  upload: i18n('uploadCoverImage'),
  uploading: i18n('uploading'),
  stillUploading: i18n('imageStillUploading'),
  preview: i18n('coverImagePreview'),
  remove: i18n('removeImage'),
  invalidType: i18n('onlyJpgAndPng'),
  tooLarge: i18nFormat('fileSizeLimitX', maxImageSize),
  failed: i18n('uploadFailed'),
});

export function initCoverImageUpload(inputSelector: string): void {
  initImageUpload({ selector: '#image-editor', inputSelector, texts: imageUploadTexts() });
}
