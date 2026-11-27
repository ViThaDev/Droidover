// android.graphics.drawable.RotateDrawable -- AOSP API-1 DrawableWrapper
// that rotates its child around a pivot, with the rotation angle
// interpolated from the current level (0..10000) between fromDegrees and
// toDegrees. AOSP:
//   https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/graphics/java/android/graphics/drawable/RotateDrawable.java
// Used by indeterminate ProgressBar (a rotating spinner is a
// RotateDrawable whose level animates 0->10000 on a loop).
package android.graphics.drawable;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Rect;

public class RotateDrawable extends DrawableWrapper {
    private static final int MAX_LEVEL = 10000;

    // Android libraries discover this named state class through reflection.
    // Keep the drawing values in the state itself so reflective updates and
    // public setters affect the same data.
    private RotateState mState;
    private boolean mMutated;

    public RotateDrawable() { this(new RotateState(null), null); }
    public RotateDrawable(Drawable child) {
        this();
        setDrawable(child);
    }
    private RotateDrawable(RotateState state, Resources resources) {
        super(null);
        mState = state;
        if (state.mDrawableState != null) {
            super.setWrappedDrawable(state.mDrawableState.newDrawable(resources));
        }
    }

    @Override public void setWrappedDrawable(Drawable child) {
        super.setWrappedDrawable(child);
        if (mState != null) {
            mState.mDrawableState = child == null ? null : child.getConstantState();
        }
    }

    @Override public ConstantState getConstantState() {
        Drawable child = getDrawable();
        if (child != null && child.getConstantState() == null) return null;
        mState.mDrawableState = child == null ? null : child.getConstantState();
        mState.mChangingConfigurations = getChangingConfigurations();
        return mState;
    }

    @Override public Drawable mutate() {
        if (!mMutated) {
            mState = new RotateState(mState);
            Drawable child = getDrawable();
            if (child != null) setDrawable(child.mutate());
            mMutated = true;
        }
        return this;
    }

    static final class RotateState extends ConstantState {
        boolean mPivotXRel = true;
        boolean mPivotYRel = true;
        float mPivotX = 0.5f;
        float mPivotY = 0.5f;
        float mFromDegrees;
        float mToDegrees = 360f;
        float mCurrentDegrees;
        int mChangingConfigurations;
        Drawable.ConstantState mDrawableState;

        RotateState(RotateState other) {
            if (other == null) return;
            mPivotXRel = other.mPivotXRel;
            mPivotYRel = other.mPivotYRel;
            mPivotX = other.mPivotX;
            mPivotY = other.mPivotY;
            mFromDegrees = other.mFromDegrees;
            mToDegrees = other.mToDegrees;
            mCurrentDegrees = other.mCurrentDegrees;
            mChangingConfigurations = other.mChangingConfigurations;
            mDrawableState = other.mDrawableState;
        }
        @Override public Drawable newDrawable() { return newDrawable(null); }
        @Override public Drawable newDrawable(Resources resources) {
            return new RotateDrawable(this, resources);
        }
        @Override public int getChangingConfigurations() {
            return mChangingConfigurations | (mDrawableState == null ? 0
                    : mDrawableState.getChangingConfigurations());
        }
    }

    public void setFromDegrees(float fromDegrees) { mState.mFromDegrees = fromDegrees; invalidateSelf(); }
    public float getFromDegrees() { return mState.mFromDegrees; }
    public void setToDegrees(float toDegrees) { mState.mToDegrees = toDegrees; invalidateSelf(); }
    public float getToDegrees() { return mState.mToDegrees; }

    public void setPivotX(float pivotX) { mState.mPivotX = pivotX; invalidateSelf(); }
    public float getPivotX() { return mState.mPivotX; }
    public void setPivotY(float pivotY) { mState.mPivotY = pivotY; invalidateSelf(); }
    public float getPivotY() { return mState.mPivotY; }
    public void setPivotXRelative(boolean relative) { mState.mPivotXRel = relative; invalidateSelf(); }
    public boolean isPivotXRelative() { return mState.mPivotXRel; }
    public void setPivotYRelative(boolean relative) { mState.mPivotYRel = relative; invalidateSelf(); }
    public boolean isPivotYRelative() { return mState.mPivotYRel; }

    @Override public void draw(Canvas canvas) {
        final Drawable d = getDrawable();
        if (d == null) return;
        final Rect bounds = getBounds();
        final int w = bounds.width();
        final int h = bounds.height();
        final float px = mState.mPivotXRel ? (w * mState.mPivotX) : mState.mPivotX;
        final float py = mState.mPivotYRel ? (h * mState.mPivotY) : mState.mPivotY;

        final int saved = canvas.save();
        canvas.rotate(mState.mCurrentDegrees, px + bounds.left, py + bounds.top);
        d.draw(canvas);
        canvas.restoreToCount(saved);
    }

    @Override public boolean onLevelChange(int level) {
        super.onLevelChange(level);
        float value = level / (float) MAX_LEVEL;
        mState.mCurrentDegrees = mState.mFromDegrees + (mState.mToDegrees - mState.mFromDegrees) * value;
        invalidateSelf();
        return true;
    }
}
