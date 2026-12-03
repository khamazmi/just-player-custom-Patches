TouchEventFingerprint.method.addInstructions(
    0,
    """
        invoke-static {p0, p1}, Lapp/template/extension/extension/ExamplePatch;->handleTouch(Landroid/view/View;Landroid/view/MotionEvent;)Z
        move-result v0
        if-eqz v0, :morphe_lock_continue
        const/4 v0, 0x1
        return v0
        :morphe_lock_continue
    """
)
