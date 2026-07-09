package com.overlaymanager.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageButton
import android.widget.Switch
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class LayerAdapter(
    private val onEdit: (OverlayLayer) -> Unit,
    private val onDelete: (OverlayLayer) -> Unit,
    private val onToggleEnabled: (OverlayLayer, Boolean) -> Unit
) : RecyclerView.Adapter<LayerAdapter.LayerViewHolder>() {

    private val items = mutableListOf<OverlayLayer>()

    fun submitList(newItems: List<OverlayLayer>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    inner class LayerViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.textLayerName)
        val subtitle: TextView = view.findViewById(R.id.textLayerSubtitle)
        val enabledSwitch: Switch = view.findViewById(R.id.switchEnabled)
        val deleteButton: ImageButton = view.findViewById(R.id.buttonDelete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LayerViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_layer, parent, false)
        return LayerViewHolder(view)
    }

    override fun onBindViewHolder(holder: LayerViewHolder, position: Int) {
        val layer = items[position]
        holder.name.text = layer.name
        holder.subtitle.text = holder.itemView.context.getString(
            R.string.layer_subtitle_format,
            layer.widthPx, layer.heightPx, layer.alpha
        )

        holder.enabledSwitch.setOnCheckedChangeListener(null)
        holder.enabledSwitch.isChecked = layer.enabled
        holder.enabledSwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            onToggleEnabled(layer, checked)
        }

        holder.itemView.setOnClickListener { onEdit(layer) }
        holder.deleteButton.setOnClickListener { onDelete(layer) }
    }

    override fun getItemCount(): Int = items.size
}
