package com.talkiwalkie.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.talkiwalkie.databinding.ItemPeerBinding
import com.talkiwalkie.model.Peer

class PeerAdapter : ListAdapter<Peer, PeerAdapter.PeerViewHolder>(PeerDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PeerViewHolder {
        val binding = ItemPeerBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return PeerViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PeerViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class PeerViewHolder(
        private val binding: ItemPeerBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(peer: Peer) {
            binding.tvPeerName.text = peer.displayName
            binding.tvInitial.text = peer.displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            binding.ivTalking.isVisible = peer.isTalking
            binding.talkingRipple.isVisible = peer.isTalking
        }
    }

    private object PeerDiff : DiffUtil.ItemCallback<Peer>() {
        override fun areItemsTheSame(old: Peer, new: Peer) = old.id == new.id
        override fun areContentsTheSame(old: Peer, new: Peer) = old == new
    }
}
