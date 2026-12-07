package com.example.billspliter

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.text.NumberFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var db: FirebaseFirestore
    private lateinit var adapter: GroupBillAdapter
    private val billList = mutableListOf<SplitBill>()
    private val rupiahFormat = NumberFormat.getNumberInstance(Locale("id", "ID"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        db = FirebaseFirestore.getInstance()

        val topHeaderContent = findViewById<LinearLayout>(R.id.topHeaderContent)
        val ivSushiHero = findViewById<ImageView>(R.id.ivSushiHero)
        val cardFeaturedBill = findViewById<LinearLayout>(R.id.cardFeaturedBill)
        val tvFeaturedAmount = findViewById<TextView>(R.id.tvFeaturedAmount)
        val tvFeaturedTitle = findViewById<TextView>(R.id.tvFeaturedTitle)
        val tvSessionCount = findViewById<TextView>(R.id.tvSessionCount)
        val layoutEmptyState = findViewById<LinearLayout>(R.id.layoutEmptyState)
        val rvGroupBills = findViewById<RecyclerView>(R.id.rvGroupBills)
        val btnSplitNow = findViewById<MaterialButton>(R.id.btnSplitNow)

        // Otomatis menyesuaikan jarak atas di bawah jam & kamera depan (status bar)
        val baseHorizontalPx = (20 * resources.displayMetrics.density).toInt()
        val extraTopPx = (16 * resources.displayMetrics.density).toInt()
        val baseBottomPx = (26 * resources.displayMetrics.density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(topHeaderContent) { view, insets ->
            val statusBarHeight = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            view.setPadding(
                baseHorizontalPx,
                statusBarHeight + extraTopPx,
                baseHorizontalPx,
                baseBottomPx
            )
            insets
        }

        // Jalankan animasi masuk + animasi sushi melayang lembut
        playEntranceAnimations(topHeaderContent, cardFeaturedBill, rvGroupBills)
        startFloatingSushiAnimation(ivSushiHero)

        adapter = GroupBillAdapter(billList) { selectedBill ->
            val intent = Intent(this, SplitBillActivity::class.java)
            intent.putExtra("BILL_ID", selectedBill.id)
            startActivity(intent)
        }

        rvGroupBills.layoutManager = LinearLayoutManager(this)
        rvGroupBills.adapter = adapter

        // Membuat folder saling bertumpuk sehingga tab atas tiap bill terlihat rapi
        val overlapPx = (82 * resources.displayMetrics.density).toInt()
        rvGroupBills.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(
                outRect: Rect,
                view: View,
                parent: RecyclerView,
                state: RecyclerView.State
            ) {
                val pos = parent.getChildAdapterPosition(view)
                if (pos > 0) {
                    outRect.top = -overlapPx
                }
            }
        })

        val openNewSplit = {
            startActivity(Intent(this, SplitBillActivity::class.java))
        }

        btnSplitNow.setOnClickListener { view ->
            animateClickPulse(view) { openNewSplit() }
        }
        cardFeaturedBill.setOnClickListener { view ->
            animateClickPulse(view) { openNewSplit() }
        }

        db.collection("split_bills")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshots, error ->
                if (error != null) {
                    Toast.makeText(this, "Gagal memuat data: ${error.message}", Toast.LENGTH_SHORT).show()
                    return@addSnapshotListener
                }

                if (snapshots != null) {
                    billList.clear()
                    for (doc in snapshots.documents) {
                        val bill = doc.toObject(SplitBill::class.java)
                        if (bill != null) {
                            bill.id = doc.id
                            billList.add(bill)
                        }
                    }
                    adapter.notifyDataSetChanged()
                    tvSessionCount.text = "${billList.size}"

                    if (billList.isEmpty()) {
                        layoutEmptyState.visibility = View.VISIBLE
                        tvFeaturedTitle.text = "Belum ada tagihan"
                        tvFeaturedAmount.text = "Rp 0"
                    } else {
                        layoutEmptyState.visibility = View.GONE
                        val latest = billList.first()
                        tvFeaturedTitle.text = "🍣 ${latest.title}"
                        tvFeaturedAmount.text = "Rp ${rupiahFormat.format(latest.totalBill)}"
                    }
                }
            }
    }

    private fun startFloatingSushiAnimation(sushiView: View) {
        val translateY = PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, -10f, 10f)
        val rotation = PropertyValuesHolder.ofFloat(View.ROTATION, -3.5f, 3.5f)
        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.98f, 1.03f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.98f, 1.03f)

        ObjectAnimator.ofPropertyValuesHolder(sushiView, translateY, rotation, scaleX, scaleY).apply {
            duration = 2200
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun playEntranceAnimations(header: View, featuredCard: View, listBill: View) {
        val interpolator = DecelerateInterpolator()

        header.alpha = 0f
        header.translationY = -12f
        header.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(420)
            .setInterpolator(interpolator)
            .start()

        featuredCard.alpha = 0f
        featuredCard.scaleX = 0.92f
        featuredCard.scaleY = 0.92f
        featuredCard.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(120)
            .setDuration(500)
            .setInterpolator(interpolator)
            .start()

        listBill.alpha = 0f
        listBill.translationY = 45f
        listBill.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(220)
            .setDuration(520)
            .setInterpolator(interpolator)
            .start()
    }

    private fun animateClickPulse(view: View, onEnd: () -> Unit) {
        view.animate()
            .scaleX(0.95f)
            .scaleY(0.95f)
            .setDuration(90)
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(90)
                    .withEndAction { onEnd() }
                    .start()
            }
            .start()
    }
}
