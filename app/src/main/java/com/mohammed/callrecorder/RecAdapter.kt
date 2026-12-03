package com.mohammed.callrecorder

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecAdapter(
    private val onPlay: (Rec) -> Unit,
    private val onMore: (Rec, View) -> Unit
) : RecyclerView.Adapter<RecAdapter.VH>() {

    private var items: List<Rec> = emptyList()
    private var playingPath: String? = null
    private var playing = false
    private val df = SimpleDateFormat("d MMM yyyy  •  hh:mm a", Locale.getDefault())

    fun submit(l: List<Rec>) {
        items = l
        notifyDataSetChanged()
    }

    fun setPlaying(path: String?, p: Boolean) {
        playingPath = path
        playing = p
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val img: ImageView = v.findViewById(R.id.imgDir)
        val tvName: TextView = v.findViewById(R.id.tvName)
        val tvInfo: TextView = v.findViewById(R.id.tvInfo)
        val tvDate: TextView = v.findViewById(R.id.tvDate)
        val btnPlay: ImageButton = v.findViewById(R.id.btnPlay)
        val btnMore: ImageButton = v.findViewById(R.id.btnMore)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_recording, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val r = items[position]
        val c = h.itemView.context
        h.tvName.text = r.name
        val parts = mutableListOf<String>()
        if (r.number.isNotEmpty() && r.number != r.name) parts.add(r.number)
        parts.add(if (r.incoming) "واردة" else "صادرة")
        parts.add(fmtDuration(r.durationMs))
        parts.add(fmtSize(r.file.length()))
        h.tvInfo.text = parts.joinToString("  •  ")
        h.tvDate.text = df.format(Date(r.time))
        h.img.setImageResource(if (r.incoming) R.drawable.ic_incoming else R.drawable.ic_outgoing)
        h.img.background.mutate().setTint(
            ContextCompat.getColor(c, if (r.incoming) R.color.green else R.color.primary)
        )
        val isPlaying = r.file.path == playingPath && playing
        h.btnPlay.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        h.btnPlay.setOnClickListener { onPlay(r) }
        h.itemView.setOnClickListener { onPlay(r) }
        h.btnMore.setOnClickListener { onMore(r, it) }
    }
}
