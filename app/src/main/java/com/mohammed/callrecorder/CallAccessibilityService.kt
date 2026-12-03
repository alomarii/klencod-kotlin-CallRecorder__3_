package com.mohammed.callrecorder

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * خدمة فارغة: وجود خدمة إتاحة مفعّلة يسمح في أندرويد 10 وما فوق
 * للتطبيق بالوصول للميكروفون أثناء المكالمة. لا تقرأ أي محتوى من الشاشة.
 */
class CallAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
